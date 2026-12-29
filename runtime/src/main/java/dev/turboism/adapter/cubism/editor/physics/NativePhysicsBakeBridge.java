package dev.turboism.adapter.cubism.editor.physics;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import dev.turboism.mapping.verification.selector.EditorPhysicsBakeSelectorContract;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.cubism.event.PhysicsBakeLifecycleEvent;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import javax.swing.SwingUtilities;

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
    private static final String BAKE_LABEL = "Cubism physics bake";
    private static final String UNDO_LABEL = "Turboism: Bake Physics";
    private static final int NON_LOOP_SETTLE_TAIL_FRAMES = 100;
    private static final int MAX_TRACK_DEPTH = 64;
    private static final float STEP_EPSILON = 1e-6f;
    private static final int BAKE_WORKER_QUEUE_CAPACITY = 16;

    private static final String ALIAS_APP_INSTANCE = "cubism.editor-model.app-controller.instance";
    private static final String ALIAS_CURRENT_PROJECT = "cubism.editor-model.app-controller.current-project";
    private static final String ALIAS_PROJECT_CHILDREN = "cubism.editor-model.project.children";
    private static final String ALIAS_ANIM_CONTENT_CLASS = "cubism.editor-model.animation-file-content.class";
    private static final String ALIAS_ANIM_CONTENT_ANIMATION = "cubism.editor-model.animation-file-content.animation";
    private static final String ALIAS_ANIM_CONTENT_SCENE_DOCS = "cubism.editor-model.animation-file-content.scene-docs";
    private static final String ALIAS_ANIM_CONTENT_ADD_SCENE = "cubism.editor-model.animation-file-content.add-scene";
    private static final String ALIAS_ANIM_CONTENT_DELETE_SCENE =
            "cubism.editor-model.animation-file-content.delete-scene";
    private static final String ALIAS_ANIMATION_CLASS = "cubism.editor-model.animation.class";
    private static final String ALIAS_ANIMATION_NAME = "cubism.editor-model.animation.name";
    private static final String ALIAS_ANIMATION_SCENES = "cubism.editor-model.animation.scenes";
    private static final String ALIAS_SCENE_CLASS = "cubism.editor-model.scene-source.class";
    private static final String ALIAS_SCENE_GUID = "cubism.editor-model.scene-source.guid";
    private static final String ALIAS_SCENE_NAME = "cubism.editor-model.scene-source.scene-name";
    private static final String ALIAS_SCENE_MOVIE_INFO = "cubism.editor-model.scene-source.movie-info";
    private static final String ALIAS_SCENE_ROOT_TRACK = "cubism.editor-model.scene-source.root-track";
    private static final String ALIAS_SCENE_INSTANCES = "cubism.editor-model.scene-source.scene-instances";
    private static final String ALIAS_SCENE_DEEP_COPY = "cubism.editor-model.scene-source.deep-copy";
    private static final String ALIAS_SCENE_SET_GUID = "cubism.editor-model.scene-source.set-guid";
    private static final String ALIAS_SCENE_SET_NAME = "cubism.editor-model.scene-source.set-scene-name";
    private static final String ALIAS_SCENE_GUID_CREATE = "cubism.editor-model.scene-guid.create";
    private static final String ALIAS_SCENE_DOC_CLASS = "cubism.editor-model.scene-document.class";
    private static final String ALIAS_SCENE_DOC_SOURCE = "cubism.editor-model.scene-document.scene-source";
    private static final String ALIAS_SCENE_DOC_EDIT_MODE = "cubism.editor-model.scene-document.current-edit-mode";
    private static final String ALIAS_SCENE_DOC_COMPLETE_PACK = "cubism.editor-model.scene-document.complete-pack";
    private static final String ALIAS_SCENE_DOC_UPDATE_MODIFIED = "cubism.editor-model.scene-document.update-modified";
    private static final String ALIAS_SCENE_INSTANCE_CLASS = "cubism.editor-model.scene-instance.class";
    private static final String ALIAS_SCENE_INSTANCE_TIME = "cubism.editor-model.scene-instance.current-time";
    private static final String ALIAS_SCENE_TIME_FRAME = "cubism.editor-model.scene-time.frame";
    private static final String ALIAS_SCENE_TIME_SET_FRAME = "cubism.editor-model.scene-time.set-frame";
    private static final String ALIAS_MOVIE_START = "cubism.editor-model.movie-info.start-frame";
    private static final String ALIAS_MOVIE_DURATION = "cubism.editor-model.movie-info.duration";
    private static final String ALIAS_MOVIE_FPS = "cubism.editor-model.movie-info.fps";
    private static final String ALIAS_MOVIE_LOOP = "cubism.editor-model.movie-info.loop-motion";
    private static final String ALIAS_TRACK_GROUP_CLASS = "cubism.editor-model.track-group.class";
    private static final String ALIAS_TRACK_GROUP_CHILDREN = "cubism.editor-model.track-group.children";
    private static final String ALIAS_TRACK_SOURCE_GUID = "cubism.editor-model.track-source.guid";
    private static final String ALIAS_TRACK_EFFECT_MANAGER = "cubism.editor-model.track-source.effect-manager";
    private static final String ALIAS_EFFECT_MANAGER_EFFECTS = "cubism.editor-model.effect-manager.effects";
    private static final String ALIAS_EFFECT_PARAM_CLASS = "cubism.editor-model.effect-parameter.class";
    private static final String ALIAS_EFFECT_ATTRS = "cubism.editor-model.effect.attrs";
    private static final String ALIAS_ATTR_ID = "cubism.editor-model.attr.id";
    private static final String ALIAS_ATTR_KEY_FRAMES = "cubism.editor-model.attr.key-frames";
    private static final String ALIAS_ATTR_REMOVE_VALUE_AUTO = "cubism.editor-model.attr.remove-value-auto";
    private static final String ALIAS_ATTR_F_CLASS = "cubism.editor-model.attr-f.class";
    private static final String ALIAS_ATTR_F_VALUE_DATA = "cubism.editor-model.attr-f.value-data";
    private static final String ALIAS_SEQ_CLASS = "cubism.editor-model.mutable-sequence.class";
    private static final String ALIAS_SEQ_CREATE = "cubism.editor-model.mutable-sequence.create";
    private static final String ALIAS_SEQ_COMPANION = "cubism.editor-model.mutable-sequence.companion";
    private static final String ALIAS_SEQ_OPTIMIZE = "cubism.editor-model.mutable-sequence.optimize-curve";
    private static final String ALIAS_SEQ_CLEAR = "cubism.editor-model.mutable-sequence.clear";
    private static final String ALIAS_SEQ_DOUBLE_VALUE = "cubism.editor-model.mutable-sequence.double-value";
    private static final String ALIAS_SEQ_SET_DOUBLE_AUTO =
            "cubism.editor-model.mutable-sequence.set-double-value-auto";
    private static final String ALIAS_SEQ_CURVE_TYPE = "cubism.editor-model.mutable-sequence.curve-type";
    private static final String ALIAS_SEQ_SET_CURVE_TYPE = "cubism.editor-model.mutable-sequence.set-curve-type";
    private static final String ALIAS_SEQ_POINT = "cubism.editor-model.mutable-sequence.point";
    private static final String ALIAS_SEQ_POINTS = "cubism.editor-model.mutable-sequence.points";
    private static final String ALIAS_SEQ_FORCE_UPDATE = "cubism.editor-model.mutable-sequence.force-update";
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
    private static final String ALIAS_EDIT_BEGIN = "cubism.editor-model.edit-mode-base.begin";
    private static final String ALIAS_EDIT_END = "cubism.editor-model.edit-mode-base.end";
    private static final String ALIAS_SIMPLE_UNDO_CREATE = "cubism.editor-model.simple-undo.create";
    private static final String ALIAS_LAMBDA_UNDO_CREATE = "cubism.editor-model.lambda-undo.create";
    private static final String ALIAS_UNDO_ADD = "cubism.editor-model.undo.add";
    private static final String ALIAS_UNDO_ADD_LISTENER = "cubism.editor-model.undo.add-listener";
    private static final String ALIAS_UNDO_LISTENER_CLASS = "cubism.editor-model.undo-listener.class";
    private static final String ALIAS_PACK_UPDATE_PROJECT = "cubism.editor-model.complete-pack.update-project";
    private static final String ALIAS_PACK_REPAINT = "cubism.editor-model.complete-pack.repaint-canvas";

    private static final String ALIAS_MODEL_SOURCE_CREATE_INSTANCE =
            "cubism.editor-model.model-source.create-model-instance";
    private static final String ALIAS_RENDER_TYPE_NORMAL = "cubism.editor-model.render-type.normal";
    private static final String ALIAS_MODEL_SAVE_PARAMS = "cubism.editor-model.model.save-parameters";
    private static final String ALIAS_MODEL_LOAD_PARAMS = "cubism.editor-model.model.load-parameters";
    private static final String ALIAS_MODEL_PARAM_SET = "cubism.editor-model.model.parameter-set";
    private static final String ALIAS_PARAM_SET_PARAMS = "cubism.editor-model.parameter-set.parameters";
    private static final String ALIAS_PARAM_ID = "cubism.editor-model.parameter.id";
    private static final String ALIAS_PARAM_VALUE = "cubism.editor-model.parameter.value";
    private static final String ALIAS_PARAM_SET_VALUE = "cubism.editor-model.parameter.set-value";
    private static final String ALIAS_PARAM_SOURCE = "cubism.editor-model.parameter.source";
    private static final String ALIAS_PARAM_SOURCE_DEFAULT = "cubism.editor-model.parameter-source.default";
    private static final String ALIAS_PARAM_SOURCE_GUID = "cubism.editor-model.parameter-source.guid";

    private static final String ALIAS_PHYSICS_SET = "cubism.editor-model.model-source.physics-settings-source-set";
    private static final String ALIAS_PHYSICS_SOURCES = "cubism.editor-model.physics-settings-source-set.sources";
    private static final String ALIAS_PHYSICS_GRAVITY = "cubism.editor-model.physics-settings-source-set.gravity";
    private static final String ALIAS_PHYSICS_WIND = "cubism.editor-model.physics-settings-source-set.wind";
    private static final String ALIAS_PHYSICS_SETTING_FPS =
            "cubism.editor-model.physics-settings-source-set.setting-fps";
    private static final String ALIAS_PHYSICS_GROUP_ID = "cubism.editor-model.physics-settings-source.id";
    private static final String ALIAS_PHYSICS_GROUP_NAME = "cubism.editor-model.physics-settings-source.name";
    private static final String ALIAS_PHYSICS_GROUP_ENABLE = "cubism.editor-model.physics-settings-source.enable";
    private static final String ALIAS_PHYSICS_GROUP_OUTPUTS = "cubism.editor-model.physics-settings-source.outputs";
    private static final String ALIAS_PHYSICS_OUTPUT_DEST = "cubism.editor-model.physics-output.destination";
    private static final String ALIAS_PHYSICS_CTRL_COMPANION = "cubism.editor-model.physics-controller.companion";
    private static final String ALIAS_PHYSICS_CTRL_STEP = "cubism.editor-model.physics-controller.step";
    private static final String ALIAS_PHYSICS_ENGINE_CREATE = "cubism.editor-model.physics-engine.create";
    private static final String ALIAS_PHYSICS_NOOP_CALLBACK = "cubism.editor-model.physics-bake.noop-callback";

    private static final String ALIAS_ID_VALUE = "cubism.editor-model.id.value";
    private static final String ALIAS_GUID_VALUE = "cubism.editor-model.guid.value";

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
        return DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    events.before(PhysicsBakeLifecycleEvent.Mode.SYNC, identity, targetScene);

                    boolean finalized = false;
                    int bakedParameterCount = 0;
                    int totalKeyframesWritten = 0;
                    BakeSnapshot snapshot = null;
                    try {
                        // Stage 1: brief EDT snapshot of model state, track metadata, playheads, and pre-sampled input
                        // curves.
                        snapshot = EditorHostThread.dispatch(
                                BAKE_LABEL,
                                () -> captureBakeSnapshotOnEdt(
                                        resolver,
                                        modelGuard,
                                        authoringCoordinator,
                                        identity,
                                        modelSource,
                                        model,
                                        request));

                        // Stage 2: run two-pass physics simulation directly on the calling background thread.
                        final Map<ParameterId, double[]> simulated = simulateOffEdt(resolver, snapshot);

                        // Stage 3: re-validate and commit in a single native Undo group on the Swing EDT.
                        final BakeSnapshot capturedSnapshot = snapshot;
                        final PhysicsSettings.PhysicsBakeResult result = EditorHostThread.dispatch(
                                BAKE_LABEL,
                                () -> commitAndCleanupOnEdt(
                                        resolver,
                                        modelGuard,
                                        authoringCoordinator,
                                        identity,
                                        model,
                                        capturedSnapshot,
                                        simulated,
                                        request));
                        finalized = true;
                        bakedParameterCount = result.keyframeCountsByParameter().size();
                        totalKeyframesWritten = result.totalKeyframesWritten();
                        events.on(
                                PhysicsBakeLifecycleEvent.Mode.SYNC,
                                identity,
                                targetScene,
                                bakedParameterCount,
                                totalKeyframesWritten);
                        return result;
                    } finally {
                        try {
                            if (!finalized && snapshot != null) {
                                cleanupAfterFailure(resolver, snapshot);
                            }
                        } finally {
                            events.after(
                                    PhysicsBakeLifecycleEvent.Mode.SYNC,
                                    identity,
                                    targetScene,
                                    finalized,
                                    bakedParameterCount,
                                    totalKeyframesWritten);
                        }
                    }
                },
                ignored -> true);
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
        return DeferredSemanticLifecycleScope.enterAsyncConfirmedIfPresent(() -> {
                    events.before(PhysicsBakeLifecycleEvent.Mode.ASYNC, identity, targetScene);
                    final AtomicBoolean afterPublished = new AtomicBoolean(false);

                    // Stage 1: brief EDT snapshot (runs inline when already on the EDT, or dispatches once).
                    final BakeSnapshot snapshot;
                    boolean stage1Completed = false;
                    try {
                        snapshot = EditorHostThread.dispatch(
                                BAKE_LABEL,
                                () -> captureBakeSnapshotOnEdt(
                                        resolver,
                                        modelGuard,
                                        authoringCoordinator,
                                        identity,
                                        modelSource,
                                        model,
                                        request));
                        stage1Completed = true;
                    } finally {
                        if (!stage1Completed && afterPublished.compareAndSet(false, true)) {
                            events.after(PhysicsBakeLifecycleEvent.Mode.ASYNC, identity, targetScene, false, 0, 0);
                        }
                    }

                    // Stage 2: off-EDT simulation on the event-driven worker executor.
                    final CompletableFuture<Map<ParameterId, double[]>> simFuture;
                    boolean stage2Submitted = false;
                    try {
                        simFuture =
                                CompletableFuture.supplyAsync(() -> simulateOffEdt(resolver, snapshot), workerExecutor);
                        stage2Submitted = true;
                    } finally {
                        if (!stage2Submitted) {
                            try {
                                cleanupAfterFailure(resolver, snapshot);
                            } finally {
                                if (afterPublished.compareAndSet(false, true)) {
                                    events.after(
                                            PhysicsBakeLifecycleEvent.Mode.ASYNC, identity, targetScene, false, 0, 0);
                                }
                            }
                        }
                    }

                    // Stage 3: deliver commit or cleanup to the Swing EDT via invokeLater callback.
                    final CompletableFuture<PhysicsSettings.PhysicsBakeResult> resultFuture = new CompletableFuture<>();
                    simFuture.whenComplete((simulated, failure) -> {
                        if (failure != null) {
                            final Throwable cause = failure instanceof CompletionException ce && ce.getCause() != null
                                    ? ce.getCause()
                                    : failure;
                            SwingUtilities.invokeLater(() -> {
                                try {
                                    restoreModelParamsOnce(resolver, snapshot);
                                    restorePlayheadsAndExitSession(resolver, snapshot);
                                } catch (final Throwable cleanupFailure) {
                                    FatalErrors.rethrowIfFatal(cleanupFailure);
                                    cause.addSuppressed(cleanupFailure);
                                } finally {
                                    try {
                                        exitBakeSessionOnce(snapshot);
                                    } finally {
                                        if (afterPublished.compareAndSet(false, true)) {
                                            events.after(
                                                    PhysicsBakeLifecycleEvent.Mode.ASYNC,
                                                    identity,
                                                    targetScene,
                                                    false,
                                                    0,
                                                    0);
                                        }
                                    }
                                }
                                resultFuture.completeExceptionally(cause);
                            });
                            return;
                        }
                        SwingUtilities.invokeLater(() -> {
                            boolean committed = false;
                            int bakedParameterCount = 0;
                            int totalKeyframesWritten = 0;
                            try {
                                if (resultFuture.isCancelled()) {
                                    restoreModelParamsOnce(resolver, snapshot);
                                    restorePlayheadsAndExitSession(resolver, snapshot);
                                    return;
                                }
                                final PhysicsSettings.PhysicsBakeResult result = commitAndCleanupOnEdt(
                                        resolver,
                                        modelGuard,
                                        authoringCoordinator,
                                        identity,
                                        model,
                                        snapshot,
                                        simulated,
                                        request);
                                committed = true;
                                bakedParameterCount =
                                        result.keyframeCountsByParameter().size();
                                totalKeyframesWritten = result.totalKeyframesWritten();
                                events.on(
                                        PhysicsBakeLifecycleEvent.Mode.ASYNC,
                                        identity,
                                        targetScene,
                                        bakedParameterCount,
                                        totalKeyframesWritten);
                                resultFuture.complete(result);
                            } catch (final Throwable commitFailure) {
                                FatalErrors.rethrowIfFatal(commitFailure);
                                resultFuture.completeExceptionally(commitFailure);
                            } finally {
                                try {
                                    exitBakeSessionOnce(snapshot);
                                } finally {
                                    if (afterPublished.compareAndSet(false, true)) {
                                        events.after(
                                                PhysicsBakeLifecycleEvent.Mode.ASYNC,
                                                identity,
                                                targetScene,
                                                committed,
                                                bakedParameterCount,
                                                totalKeyframesWritten);
                                    }
                                }
                            }
                        });
                    });
                    resultFuture.whenComplete((ignored, failure) -> {
                        if (resultFuture.isCancelled()) {
                            simFuture.cancel(false);
                        }
                    });
                    return resultFuture;
                })
                .toCompletableFuture();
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

    private static BakeSnapshot captureBakeSnapshotOnEdt(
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

        final TargetContext target = resolveTarget(resolver, request.target());
        final Object movieInfo = resolver.invoke(ALIAS_SCENE_MOVIE_INFO, target.sceneSource);
        final int sceneStart = intValue(resolver.invoke(ALIAS_MOVIE_START, movieInfo), "scene start frame");
        final int sceneDuration = intValue(resolver.invoke(ALIAS_MOVIE_DURATION, movieInfo), "scene duration");
        final double sceneFps =
                positiveOrDefault(doubleValue(resolver.invoke(ALIAS_MOVIE_FPS, movieInfo), "scene fps"), 30.0);
        final boolean loopMotion = flag(resolver.invoke(ALIAS_MOVIE_LOOP, movieInfo), "scene loop flag");

        final int sceneEnd = sceneStart + Math.max(0, sceneDuration - 1);
        final int fromFrame = request.fromFrame().orElse(sceneStart);
        final int toFrame = request.toFrame().orElse(sceneEnd);
        if (toFrame < fromFrame) {
            throw new IllegalArgumentException("endFrame (" + toFrame + ") must be >= startFrame (" + fromFrame + ").");
        }
        final boolean partialRange = fromFrame > sceneStart || toFrame < sceneEnd;

        final Map<ParameterId, FloatAttrBinding> trackAttrs = collectTrackFloatAttributes(resolver, target.trackSource);
        if (trackAttrs.isEmpty()) {
            throw new IllegalArgumentException("Target animation track has no float parameter attributes: "
                    + request.target().trackGuid());
        }

        final Object physicsSet = resolver.invoke(ALIAS_PHYSICS_SET, modelSource);
        if (physicsSet == null) {
            throw new IllegalStateException("Model has no physics settings configured.");
        }
        final double settingFps = positiveOrDefault(
                doubleValue(resolver.invoke(ALIAS_PHYSICS_SETTING_FPS, physicsSet), "physics setting fps"), 30.0);
        final double effectivePhysicsFps = request.framesPerSecond().orElse(settingFps);

        final List<PlayheadSnapshot> savedPlayheads = capturePlayheads(resolver, target.sceneSource);
        final AnimationBakingBridge.SessionToken sessionToken = AnimationBakingBridge.enterBakeSession(
                modelSource, AnimationBakingBridge.BakeKind.PHYSICS_TO_ANIMATION);
        Object simModel = null;
        Object savedModelParams = null;
        try {
            final Object renderTypeNormal = resolver.readStaticField(ALIAS_RENDER_TYPE_NORMAL);
            simModel = resolver.invoke(ALIAS_MODEL_SOURCE_CREATE_INSTANCE, modelSource, renderTypeNormal);
            if (simModel == null) {
                throw new IllegalStateException("Cubism failed to create an isolated model instance for physics bake.");
            }
            savedModelParams = resolver.invoke(ALIAS_MODEL_SAVE_PARAMS, simModel, new HashMap<>());
            final Object paramSet = resolver.invoke(ALIAS_MODEL_PARAM_SET, simModel);
            final ParamIndex paramIndex = indexParameters(resolver, paramSet);
            final List<ParameterId> outputParams =
                    resolveTargetOutputParameters(resolver, physicsSet, paramIndex, trackAttrs, request);
            final Object gravity = resolver.invoke(ALIAS_PHYSICS_GRAVITY, physicsSet);
            final Object wind = resolver.invoke(ALIAS_PHYSICS_WIND, physicsSet);
            final Object physicsCompanion = resolver.readStaticField(ALIAS_PHYSICS_CTRL_COMPANION);
            final Object noopCallback = resolver.readStaticField(ALIAS_PHYSICS_NOOP_CALLBACK);
            final List<PreSampledInput> preSampledInputs = preSampleInputCurves(
                    resolver, paramIndex, trackAttrs, fromFrame, toFrame, !request.includeBreath());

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
                    resolver.invoke(ALIAS_MODEL_LOAD_PARAMS, simModel, savedModelParams);
                }
            } catch (final Throwable cleanupFailure) {
                FatalErrors.rethrowIfFatal(cleanupFailure);
                failure.addSuppressed(cleanupFailure);
            }
            try {
                restorePlayheads(resolver, savedPlayheads);
            } catch (final Throwable cleanupFailure) {
                FatalErrors.rethrowIfFatal(cleanupFailure);
                failure.addSuppressed(cleanupFailure);
            } finally {
                AnimationBakingBridge.exitBakeSession(sessionToken);
            }
            throw failure;
        }
    }

    private static List<PreSampledInput> preSampleInputCurves(
            final VerifiedMemberResolver resolver,
            final ParamIndex paramIndex,
            final Map<ParameterId, FloatAttrBinding> trackAttrs,
            final int fromFrame,
            final int toFrame,
            final boolean excludeBreathParameter) {
        final int frameCount = toFrame - fromFrame + 1;
        final List<PreSampledInput> inputs = new ArrayList<>();
        try (VerifiedMethodCallSite seqDoubleValueSite = resolver.bind(ALIAS_SEQ_DOUBLE_VALUE)) {
            for (final Map.Entry<ParameterId, Object> entry : paramIndex.byId.entrySet()) {
                final ParameterId paramId = entry.getKey();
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

    private static Map<ParameterId, double[]> simulateOffEdt(
            final VerifiedMemberResolver resolver, final BakeSnapshot snapshot) {
        try (VerifiedMethodCallSite stepSite = resolver.bind(ALIAS_PHYSICS_CTRL_STEP);
                VerifiedMethodCallSite paramSetValueSite = resolver.bind(ALIAS_PARAM_SET_VALUE);
                VerifiedMethodCallSite paramValueSite = resolver.bind(ALIAS_PARAM_VALUE)) {
            return runTwoLoopSimulation(resolver, snapshot, stepSite, paramSetValueSite, paramValueSite);
        } finally {
            restoreModelParamsOnce(resolver, snapshot);
        }
    }

    private static PhysicsSettings.PhysicsBakeResult commitAndCleanupOnEdt(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final String identity,
            final Object model,
            final BakeSnapshot snapshot,
            final Map<ParameterId, double[]> simulated,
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

    private static void cleanupAfterFailure(final VerifiedMemberResolver resolver, final BakeSnapshot snapshot) {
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

    private static void restoreModelParamsOnce(final VerifiedMemberResolver resolver, final BakeSnapshot snapshot) {
        if (snapshot.savedModelParams() != null
                && snapshot.modelParamsRestored().compareAndSet(false, true)) {
            resolver.invoke(ALIAS_MODEL_LOAD_PARAMS, snapshot.simModel(), snapshot.savedModelParams());
        }
    }

    private static void restorePlayheadsAndExitSession(
            final VerifiedMemberResolver resolver, final BakeSnapshot snapshot) {
        try {
            if (snapshot.playheadsRestored().compareAndSet(false, true)) {
                restorePlayheads(resolver, snapshot.savedPlayheads());
            }
        } finally {
            exitBakeSessionOnce(snapshot);
        }
    }

    private static void exitBakeSessionOnce(final BakeSnapshot snapshot) {
        if (snapshot.sessionExited().compareAndSet(false, true)) {
            AnimationBakingBridge.exitBakeSession(snapshot.sessionToken());
        }
    }

    private static Map<ParameterId, double[]> runTwoLoopSimulation(
            final VerifiedMemberResolver resolver,
            final BakeSnapshot snapshot,
            final VerifiedMethodCallSite stepSite,
            final VerifiedMethodCallSite paramSetValueSite,
            final VerifiedMethodCallSite paramValueSite) {
        final Object engine = resolver.construct(ALIAS_PHYSICS_ENGINE_CREATE);
        final int fromFrame = snapshot.fromFrame();
        final int toFrame = snapshot.toFrame();
        final int frameCount = toFrame - fromFrame + 1;
        final List<ParameterId> outputParams = snapshot.outputParams();
        final int outputCount = outputParams.size();
        final Object[] outputNativeParams = new Object[outputCount];
        final double[][] outputBuffers = new double[outputCount][];
        final Map<ParameterId, double[]> recorded = new LinkedHashMap<>();
        for (int i = 0; i < outputCount; i++) {
            final ParameterId outputParam = outputParams.get(i);
            final double[] buffer = new double[frameCount];
            recorded.put(outputParam, buffer);
            outputBuffers[i] = buffer;
            outputNativeParams[i] = snapshot.paramIndex().byId.get(outputParam);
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
        final boolean[] alwaysApply = buildAlwaysApplyMask(inputs, snapshot.outputParams(), snapshot.paramIndex());

        // Pass 1: settle pass (matches Cubism Editor native physics baker).
        final int settleEnd = snapshot.loopMotion() ? toFrame : toFrame + NON_LOOP_SETTLE_TAIL_FRAMES;
        float tScene = 0.0f;
        float tPhysics = 0.0f;
        for (int frame = fromFrame; frame <= settleEnd; frame++) {
            final int sampleOffset = (!snapshot.loopMotion() && frame > toFrame) ? 0 : frame - fromFrame;
            applyPreSampledInputs(
                    paramSetValueSite, snapshot.simModel(), inputs, inputValues, alwaysApply, sampleOffset);
            tScene += dtScene;
            while (tPhysics + dtPhysics <= tScene + STEP_EPSILON) {
                tPhysics += dtPhysics;
                stepSite.invoke(physicsCompanion, stepArgs);
            }
        }

        // Pass 2: record pass carrying over settled pendulum state from Pass 1.
        tScene = 0.0f;
        tPhysics = 0.0f;
        for (int frame = fromFrame; frame <= toFrame; frame++) {
            final int index = frame - fromFrame;
            applyPreSampledInputs(paramSetValueSite, snapshot.simModel(), inputs, inputValues, alwaysApply, index);
            tScene += dtScene;
            while (tPhysics + dtPhysics <= tScene + STEP_EPSILON) {
                tPhysics += dtPhysics;
                stepSite.invoke(physicsCompanion, stepArgs);
            }
            for (int i = 0; i < outputCount; i++) {
                final Object nativeParam = outputNativeParams[i];
                final double value = nativeParam == null
                        ? 0.0
                        : doubleValue(paramValueSite.invoke(nativeParam), "physics output value");
                outputBuffers[i][index] = value;
            }
        }
        return recorded;
    }

    private static boolean[] buildAlwaysApplyMask(
            final List<PreSampledInput> inputs, final List<ParameterId> outputParams, final ParamIndex paramIndex) {
        final boolean[] mask = new boolean[inputs.size()];
        if (inputs.isEmpty() || outputParams.isEmpty()) {
            return mask;
        }
        final java.util.Set<Object> outputNativeParams =
                java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (final ParameterId outputParam : outputParams) {
            final Object nativeParam = paramIndex.byId.get(outputParam);
            if (nativeParam != null) {
                outputNativeParams.add(nativeParam);
            }
        }
        for (int i = 0; i < inputs.size(); i++) {
            mask[i] = outputNativeParams.contains(inputs.get(i).nativeParam());
        }
        return mask;
    }

    private static void applyPreSampledInputs(
            final VerifiedMethodCallSite paramSetValueSite,
            final Object modelKey,
            final List<PreSampledInput> inputs,
            final float[] inputValues,
            final boolean[] alwaysApply,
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
        for (int i = 0; i < count; i++) {
            if (alwaysApply[i] && !containsIndex(dirty, i)) {
                paramSetValueSite.invoke(inputs.get(i).nativeParam(), inputValues[i]);
            }
        }
    }

    private static boolean containsIndex(final int[] indices, final int target) {
        for (final int index : indices) {
            if (index == target) {
                return true;
            }
        }
        return false;
    }

    private static PhysicsSettings.PhysicsBakeResult commitSingleUndo(
            final VerifiedMemberResolver resolver,
            final TargetContext target,
            final Map<ParameterId, FloatAttrBinding> trackAttrs,
            final List<ParameterId> outputParams,
            final Map<ParameterId, double[]> simulated,
            final int fromFrame,
            final int toFrame,
            final boolean partialRange,
            final double effectivePhysicsFps,
            final PhysicsSettings.PhysicsBakeRequest request) {
        final Object sceneDocument = sceneDocument(resolver, target.fileContent, target.sceneSource);
        final Object editMode = resolver.invoke(ALIAS_SCENE_DOC_EDIT_MODE, sceneDocument);
        if (editMode == null) {
            throw new IllegalStateException("Editor animation scene edit mode is unavailable.");
        }
        final Object completePack = resolver.invoke(ALIAS_SCENE_DOC_COMPLETE_PACK, sceneDocument);
        final Object edit = resolver.invoke(ALIAS_EDIT_BEGIN, editMode, UNDO_LABEL);
        boolean completed = false;
        Throwable primaryFailure = null;
        Optional<String> backupSceneGuid = Optional.empty();
        final Map<ParameterId, Integer> keyframesByParameter = new LinkedHashMap<>();
        int totalKeyframesWritten = 0;

        try {
            if (request.duplicateSceneBackup()) {
                final String sourceName =
                        text(resolver.invoke(ALIAS_SCENE_NAME, target.sceneSource), "animation scene name");
                final String copyName = sourceName + "_COPY";
                final Object copy = resolver.invoke(ALIAS_SCENE_DEEP_COPY, target.sceneSource, new Object[] {null});
                final Object freshGuid = resolver.construct(ALIAS_SCENE_GUID_CREATE);
                resolver.invoke(ALIAS_SCENE_SET_GUID, copy, freshGuid);
                resolver.invoke(ALIAS_SCENE_SET_NAME, copy, copyName);

                final Object undoFn =
                        resolver.createFunctionalConstructorArgumentProxy(ALIAS_LAMBDA_UNDO_CREATE, 2, ignored -> {
                            final Object createdDoc = sceneDocument(resolver, target.fileContent, copy);
                            resolver.invoke(ALIAS_ANIM_CONTENT_DELETE_SCENE, target.fileContent, createdDoc);
                            return null;
                        });
                final Object redoFn =
                        resolver.createFunctionalConstructorArgumentProxy(ALIAS_LAMBDA_UNDO_CREATE, 3, ignored -> {
                            resolver.invoke(ALIAS_ANIM_CONTENT_ADD_SCENE, target.fileContent, copy, Boolean.FALSE);
                            return null;
                        });
                final Object backupUndo = resolver.construct(
                        ALIAS_LAMBDA_UNDO_CREATE, UNDO_LABEL, target.fileContent, undoFn, redoFn, null);
                addUndoEntry(resolver, edit, backupUndo, completePack);
                resolver.invoke(ALIAS_ANIM_CONTENT_ADD_SCENE, target.fileContent, copy, Boolean.FALSE);

                final String expectedBackupGuid = guidValue(resolver, freshGuid, "backup scene guid");
                verifyBackupScenePersisted(resolver, target.fileContent, copy, expectedBackupGuid, copyName);
                backupSceneGuid = Optional.of(expectedBackupGuid);
            }

            // Snapshot every mutated output attribute into the same GroupUndo before mutating.
            for (final ParameterId paramId : outputParams) {
                final FloatAttrBinding binding =
                        AnimationBakingBridge.resolveParameterTrack(trackAttrs, paramId, () -> trackAttrs.get(paramId));
                final Object attrUndo = resolver.construct(ALIAS_SIMPLE_UNDO_CREATE, UNDO_LABEL, binding.attr, null);
                addUndoEntry(resolver, edit, attrUndo, completePack);
            }

            final Object seqCompanion = request.curveMode() == PhysicsSettings.CurveMode.OPTIMAL_CURVE
                    ? resolver.readStaticField(ALIAS_SEQ_COMPANION)
                    : null;

            try (CommitCallSites callSites = new CommitCallSites(resolver, partialRange, request.curveMode())) {
                for (final ParameterId paramId : outputParams) {
                    final FloatAttrBinding binding = AnimationBakingBridge.resolveParameterTrack(
                            trackAttrs, paramId, () -> trackAttrs.get(paramId));
                    AnimationBakingBridge.resolveCurveBuilder(trackAttrs, binding.attr, () -> binding.sequence);
                    final double[] values = simulated.get(paramId);
                    final int pointCount = writeParameterRange(
                            resolver,
                            callSites,
                            binding,
                            values,
                            fromFrame,
                            toFrame,
                            partialRange,
                            request.curveMode(),
                            seqCompanion);
                    keyframesByParameter.put(paramId, pointCount);
                    totalKeyframesWritten += pointCount;
                }
            }

            resolver.invoke(ALIAS_PACK_UPDATE_PROJECT, completePack);
            resolver.invoke(ALIAS_PACK_REPAINT, completePack, Boolean.TRUE);
            resolver.invoke(ALIAS_SCENE_DOC_UPDATE_MODIFIED, sceneDocument);
            completed = true;
        } catch (final Throwable failure) {
            // @containment-exempt: primary failure recorded for cleanup suppression before rethrow
            primaryFailure = failure;
            throw failure;
        } finally {
            try {
                resolver.invoke(ALIAS_EDIT_END, editMode, Boolean.valueOf(!completed), null);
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

    private static void verifyBackupScenePersisted(
            final VerifiedMemberResolver resolver,
            final Object fileContent,
            final Object copy,
            final String expectedGuid,
            final String expectedName) {
        final Object createdDoc = sceneDocument(resolver, fileContent, copy);
        final Object persistedScene = resolver.invoke(ALIAS_SCENE_DOC_SOURCE, createdDoc);
        if (persistedScene == null) {
            throw new IllegalStateException("Physics bake backup scene document has no scene source.");
        }
        final String actualGuid =
                guidValue(resolver, resolver.invoke(ALIAS_SCENE_GUID, persistedScene), "backup scene guid");
        if (!expectedGuid.equals(actualGuid)) {
            throw new IllegalStateException(
                    "Physics bake backup scene guid mismatch: expected " + expectedGuid + ", actual " + actualGuid);
        }
        final String actualName = text(resolver.invoke(ALIAS_SCENE_NAME, persistedScene), "backup scene name");
        if (!expectedName.equals(actualName)) {
            throw new IllegalStateException(
                    "Physics bake backup scene name mismatch: expected " + expectedName + ", actual " + actualName);
        }
    }

    /** Preserves keyframes outside partial bake bounds to avoid erasing user-authored curves. */
    private static int writeParameterRange(
            final VerifiedMemberResolver resolver,
            final CommitCallSites callSites,
            final FloatAttrBinding binding,
            final double[] values,
            final int fromFrame,
            final int toFrame,
            final boolean partialRange,
            final PhysicsSettings.CurveMode curveMode,
            final Object seqCompanion) {
        if (partialRange) {
            final int[] existingFrames = existingKeyframeFrames(resolver, binding.attr);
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
                            resolver,
                            callSites,
                            binding,
                            values,
                            fromFrame,
                            toFrame,
                            seqCompanion,
                            hasOutOfRangeBefore,
                            hasOutOfRangeAfter,
                            preservedOutOfRangeFrames);
                }
                for (int i = 0; i < values.length; i++) {
                    callSites.seqSetDoubleAuto.invoke(binding.sequence, fromFrame + i, values[i]);
                }
                resolver.invoke(ALIAS_SEQ_FORCE_UPDATE, binding.sequence);
                return verifyBakedParameterRange(
                        resolver, binding, values, fromFrame, toFrame, curveMode, preservedOutOfRangeFrames);
            }
        }
        resolver.invoke(ALIAS_SEQ_CLEAR, binding.sequence);
        for (int i = 0; i < values.length; i++) {
            callSites.seqSetDoubleAuto.invoke(binding.sequence, fromFrame + i, values[i]);
        }
        if (curveMode == PhysicsSettings.CurveMode.OPTIMAL_CURVE) {
            resolver.invoke(ALIAS_SEQ_OPTIMIZE, seqCompanion, binding.sequence, null);
        }
        resolver.invoke(ALIAS_SEQ_FORCE_UPDATE, binding.sequence);
        return verifyBakedParameterRange(resolver, binding, values, fromFrame, toFrame, curveMode, Set.of());
    }

    private static int optimizeAndSplicePartialRange(
            final VerifiedMemberResolver resolver,
            final CommitCallSites callSites,
            final FloatAttrBinding binding,
            final double[] values,
            final int fromFrame,
            final int toFrame,
            final Object seqCompanion,
            final boolean hasOutOfRangeBefore,
            final boolean hasOutOfRangeAfter,
            final Set<Integer> preservedOutOfRangeFrames) {
        final double baseValue = values.length > 0 ? values[0] : 0.0;
        final Object tempSequence = resolver.construct(ALIAS_SEQ_CREATE, binding.attr, baseValue);
        for (int i = 0; i < values.length; i++) {
            callSites.seqSetDoubleAuto.invoke(tempSequence, fromFrame + i, values[i]);
        }
        resolver.invoke(ALIAS_SEQ_OPTIMIZE, seqCompanion, tempSequence, null);
        final Object rawPoints = resolver.invoke(ALIAS_SEQ_POINTS, tempSequence);
        if (rawPoints instanceof Object[] optimizedPoints && optimizedPoints.length > 0) {
            final List<SplicedBezierPoint> splicedPoints = new ArrayList<>(optimizedPoints.length);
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
                final boolean copyPrev = !(spliced.frame() == fromFrame && hasOutOfRangeBefore);
                final boolean copyNext = !(spliced.frame() == toFrame && hasOutOfRangeAfter);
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
            for (int i = 0; i < values.length; i++) {
                callSites.seqSetDoubleAuto.invoke(binding.sequence, fromFrame + i, values[i]);
            }
        }
        resolver.invoke(ALIAS_SEQ_FORCE_UPDATE, binding.sequence);
        return verifyBakedParameterRange(
                resolver,
                binding,
                values,
                fromFrame,
                toFrame,
                PhysicsSettings.CurveMode.OPTIMAL_CURVE,
                preservedOutOfRangeFrames);
    }

    private static int verifyBakedParameterRange(
            final VerifiedMemberResolver resolver,
            final FloatAttrBinding binding,
            final double[] values,
            final int fromFrame,
            final int toFrame,
            final PhysicsSettings.CurveMode curveMode,
            final Set<Integer> preservedOutOfRangeFrames) {
        final Object rawPoints = resolver.invoke(ALIAS_SEQ_POINTS, binding.sequence);
        if (!(rawPoints instanceof Object[] points) || points.length == 0) {
            throw new IllegalStateException(
                    "Physics bake readback failed: sequence points are unavailable or empty for range ["
                            + fromFrame
                            + ", "
                            + toFrame
                            + "].");
        }
        final int[] persistedFrameArray = existingKeyframeFrames(resolver, binding.attr);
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
            for (int i = 0; i < values.length; i++) {
                final int frame = fromFrame + i;
                if (!persistedFrames.contains(frame)) {
                    throw new IllegalStateException(
                            "Physics bake readback failed: missing persisted keyframe at frame " + frame + ".");
                }
                final double actual = doubleValue(
                        resolver.invoke(ALIAS_SEQ_DOUBLE_VALUE, binding.sequence, frame), "baked keyframe value");
                if (!Double.isFinite(actual) || Math.abs(actual - values[i]) > STEP_EPSILON) {
                    throw new IllegalStateException("Physics bake readback value mismatch at frame "
                            + frame
                            + ": expected "
                            + values[i]
                            + ", actual "
                            + actual);
                }
            }
            if (preservedOutOfRangeFrames.isEmpty() && persistedFrames.size() != values.length) {
                throw new IllegalStateException("Physics bake readback frame count mismatch: expected "
                        + values.length
                        + ", actual "
                        + persistedFrames.size());
            }
            return values.length;
        }

        int inRangePointCount = 0;
        for (final Object point : points) {
            if (point == null) {
                continue;
            }
            final int frame = intValue(resolver.invoke(ALIAS_BEZIER_PT_POS, point), "baked keyframe frame");
            final double value = doubleValue(resolver.invoke(ALIAS_BEZIER_PT_VALUE, point), "baked keyframe value");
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

    private static int[] existingKeyframeFrames(final VerifiedMemberResolver resolver, final Object attr) {
        final Object rawFrames = resolver.invoke(ALIAS_ATTR_KEY_FRAMES, attr);
        return rawFrames instanceof int[] frames ? frames : new int[0];
    }

    private static void addUndoEntry(
            final VerifiedMemberResolver resolver, final Object edit, final Object undo, final Object completePack) {
        final Object accepted = resolver.invoke(ALIAS_UNDO_ADD, edit, undo, Boolean.TRUE);
        if (!(accepted instanceof Boolean acceptedValue) || !acceptedValue) {
            throw new IllegalStateException("Cubism rejected the physics bake Undo entry.");
        }
        final Object listener = resolver.createFunctionalProxy(ALIAS_UNDO_LISTENER_CLASS, ignored -> {
            resolver.invoke(ALIAS_PACK_UPDATE_PROJECT, completePack);
            resolver.invoke(ALIAS_PACK_REPAINT, completePack, Boolean.TRUE);
            return null;
        });
        resolver.invoke(ALIAS_UNDO_ADD_LISTENER, undo, listener);
    }

    private static List<ParameterId> resolveTargetOutputParameters(
            final VerifiedMemberResolver resolver,
            final Object physicsSet,
            final ParamIndex paramIndex,
            final Map<ParameterId, FloatAttrBinding> trackAttrs,
            final PhysicsSettings.PhysicsBakeRequest request) {
        final Object rawGroups = resolver.invoke(ALIAS_PHYSICS_SOURCES, physicsSet);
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
            final Object rawGroupId = resolver.invoke(ALIAS_PHYSICS_GROUP_ID, group);
            final String groupId =
                    rawGroupId == null ? "" : text(resolver.invoke(ALIAS_ID_VALUE, rawGroupId), "group id");
            final String groupName = text(resolver.invoke(ALIAS_PHYSICS_GROUP_NAME, group), "group name");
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
            final boolean enabled = flag(resolver.invoke(ALIAS_PHYSICS_GROUP_ENABLE, group), "physics group enable");
            if (!enabled) {
                continue;
            }
            final Object rawOutputs = resolver.invoke(ALIAS_PHYSICS_GROUP_OUTPUTS, group);
            if (!(rawOutputs instanceof List<?> outputs)) {
                continue;
            }
            for (final Object output : outputs) {
                if (output == null) {
                    continue;
                }
                final Object destGuidObj = resolver.invoke(ALIAS_PHYSICS_OUTPUT_DEST, output);
                if (destGuidObj == null) {
                    continue;
                }
                final String destGuid = guidValue(resolver, destGuidObj, "physics output destination guid");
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

    private static ParamIndex indexParameters(final VerifiedMemberResolver resolver, final Object paramSet) {
        final Map<ParameterId, Object> byId = new LinkedHashMap<>();
        final Map<String, ParameterId> byGuid = new LinkedHashMap<>();
        final Map<ParameterId, Float> defaultsById = new LinkedHashMap<>();
        final Object rawParams = resolver.invoke(ALIAS_PARAM_SET_PARAMS, paramSet);
        if (rawParams instanceof List<?> params) {
            for (final Object param : params) {
                if (param == null) {
                    continue;
                }
                final Object idObj = resolver.invoke(ALIAS_PARAM_ID, param);
                final ParameterId paramId =
                        new ParameterId(text(resolver.invoke(ALIAS_ID_VALUE, idObj), "parameter id"));
                byId.put(paramId, param);
                final Object paramSource = resolver.invoke(ALIAS_PARAM_SOURCE, param);
                if (paramSource != null) {
                    final Object guidObj = resolver.invoke(ALIAS_PARAM_SOURCE_GUID, paramSource);
                    if (guidObj != null) {
                        byGuid.put(guidValue(resolver, guidObj, "parameter guid"), paramId);
                    }
                    final Object defaultVal = resolver.invoke(ALIAS_PARAM_SOURCE_DEFAULT, paramSource);
                    if (defaultVal instanceof Number number) {
                        defaultsById.put(paramId, number.floatValue());
                    }
                }
            }
        }
        return new ParamIndex(byId, byGuid, defaultsById);
    }

    private static TargetContext resolveTarget(
            final VerifiedMemberResolver resolver, final PhysicsSettings.PhysicsBakeTarget target) {
        final Object appCtrl = resolver.invokeStatic(ALIAS_APP_INSTANCE);
        final Object project = resolver.invoke(ALIAS_CURRENT_PROJECT, appCtrl);
        final Object rawChildren = resolver.invoke(ALIAS_PROJECT_CHILDREN, project);
        if (!(rawChildren instanceof List<?> children)) {
            throw new IllegalStateException("Editor project has no open documents.");
        }
        for (final Object content : children) {
            if (content == null || !resolver.isInstance(ALIAS_ANIM_CONTENT_CLASS, content)) {
                continue;
            }
            final Object animation = resolver.invoke(ALIAS_ANIM_CONTENT_ANIMATION, content);
            if (animation == null || !resolver.isInstance(ALIAS_ANIMATION_CLASS, animation)) {
                continue;
            }
            final String animName = text(resolver.invoke(ALIAS_ANIMATION_NAME, animation), "animation name");
            if (!target.animationName().equals(animName)) {
                continue;
            }
            final Object rawScenes = resolver.invoke(ALIAS_ANIMATION_SCENES, animation);
            if (!(rawScenes instanceof List<?> scenes)) {
                throw new IllegalArgumentException("Unknown animation scene guid: " + target.sceneGuid());
            }
            for (final Object sceneSource : scenes) {
                if (sceneSource == null || !resolver.isInstance(ALIAS_SCENE_CLASS, sceneSource)) {
                    continue;
                }
                final String guid =
                        guidValue(resolver, resolver.invoke(ALIAS_SCENE_GUID, sceneSource), "animation scene guid");
                if (!target.sceneGuid().equals(guid)) {
                    continue;
                }
                final Object rootTrack = resolver.invoke(ALIAS_SCENE_ROOT_TRACK, sceneSource);
                final Object trackSource = findTrackByGuid(resolver, rootTrack, target.trackGuid(), 0);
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
            final VerifiedMemberResolver resolver, final Object trackNode, final String targetGuid, final int depth) {
        if (trackNode == null || depth > MAX_TRACK_DEPTH) {
            return null;
        }
        if (resolver.isInstance(ALIAS_TRACK_GROUP_CLASS, trackNode)) {
            final Object rawChildren = resolver.invoke(ALIAS_TRACK_GROUP_CHILDREN, trackNode);
            if (rawChildren instanceof List<?> children) {
                for (final Object child : children) {
                    if (child == null) {
                        continue;
                    }
                    final String guid =
                            guidValue(resolver, resolver.invoke(ALIAS_TRACK_SOURCE_GUID, child), "track guid");
                    if (targetGuid.equals(guid)) {
                        return child;
                    }
                    final Object nested = findTrackByGuid(resolver, child, targetGuid, depth + 1);
                    if (nested != null) {
                        return nested;
                    }
                }
            }
        }
        return null;
    }

    private static Map<ParameterId, FloatAttrBinding> collectTrackFloatAttributes(
            final VerifiedMemberResolver resolver, final Object trackSource) {
        final Map<ParameterId, FloatAttrBinding> attrs = new LinkedHashMap<>();
        final Object effectManager = resolver.invoke(ALIAS_TRACK_EFFECT_MANAGER, trackSource);
        if (effectManager == null) {
            return attrs;
        }
        final Object rawEffects = resolver.invoke(ALIAS_EFFECT_MANAGER_EFFECTS, effectManager);
        if (!(rawEffects instanceof Object[] effects)) {
            return attrs;
        }
        for (final Object effect : effects) {
            if (effect == null || !resolver.isInstance(ALIAS_EFFECT_PARAM_CLASS, effect)) {
                continue;
            }
            final Object rawAttrs = resolver.invoke(ALIAS_EFFECT_ATTRS, effect);
            if (!(rawAttrs instanceof Object[] effectAttrs)) {
                continue;
            }
            for (final Object attr : effectAttrs) {
                if (attr == null || !resolver.isInstance(ALIAS_ATTR_F_CLASS, attr)) {
                    continue;
                }
                final Object idObj = resolver.invoke(ALIAS_ATTR_ID, attr);
                final String attrId = text(resolver.invoke(ALIAS_ID_VALUE, idObj), "attribute id");
                if (!attrId.startsWith(PARAMETER_ATTRIBUTE_PREFIX)
                        || attrId.length() <= PARAMETER_ATTRIBUTE_PREFIX.length()) {
                    continue;
                }
                final Object sequence = resolver.invoke(ALIAS_ATTR_F_VALUE_DATA, attr);
                if (sequence == null || !resolver.isInstance(ALIAS_SEQ_CLASS, sequence)) {
                    continue;
                }
                final ParameterId paramId = new ParameterId(attrId.substring(PARAMETER_ATTRIBUTE_PREFIX.length()));
                attrs.putIfAbsent(paramId, new FloatAttrBinding(attr, sequence));
            }
        }
        return attrs;
    }

    private static Object sceneDocument(
            final VerifiedMemberResolver resolver, final Object fileContent, final Object sceneSource) {
        final Object rawDocs = resolver.invoke(ALIAS_ANIM_CONTENT_SCENE_DOCS, fileContent);
        if (rawDocs instanceof List<?> docs) {
            for (final Object doc : docs) {
                if (doc != null
                        && resolver.isInstance(ALIAS_SCENE_DOC_CLASS, doc)
                        && resolver.invoke(ALIAS_SCENE_DOC_SOURCE, doc) == sceneSource) {
                    return doc;
                }
            }
        }
        throw new IllegalStateException("Editor animation scene document is unavailable.");
    }

    private static List<PlayheadSnapshot> capturePlayheads(
            final VerifiedMemberResolver resolver, final Object sceneSource) {
        final List<PlayheadSnapshot> snapshots = new ArrayList<>();
        final Object rawInstances = resolver.invoke(ALIAS_SCENE_INSTANCES, sceneSource);
        if (rawInstances instanceof List<?> instances) {
            for (final Object instance : instances) {
                if (instance == null || !resolver.isInstance(ALIAS_SCENE_INSTANCE_CLASS, instance)) {
                    continue;
                }
                final Object time = resolver.invoke(ALIAS_SCENE_INSTANCE_TIME, instance);
                if (time != null) {
                    final int frame = intValue(resolver.invoke(ALIAS_SCENE_TIME_FRAME, time), "scene time frame");
                    snapshots.add(new PlayheadSnapshot(time, frame));
                }
            }
        }
        return snapshots;
    }

    private static void restorePlayheads(
            final VerifiedMemberResolver resolver, final List<PlayheadSnapshot> snapshots) {
        for (final PlayheadSnapshot snapshot : snapshots) {
            resolver.invoke(ALIAS_SCENE_TIME_SET_FRAME, snapshot.sceneTime, snapshot.frame);
        }
    }

    private static String guidValue(final VerifiedMemberResolver resolver, final Object guidObj, final String label) {
        if (guidObj == null) {
            throw new IllegalStateException(label + " is unavailable.");
        }
        return text(resolver.invoke(ALIAS_GUID_VALUE, guidObj), label);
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
                final VerifiedMemberResolver resolver,
                final boolean partialRange,
                final PhysicsSettings.CurveMode curveMode) {
            this(resolver::bind, partialRange, curveMode);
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
            Map<ParameterId, Object> byId, Map<String, ParameterId> byGuid, Map<ParameterId, Float> defaultsById) {}

    private record PlayheadSnapshot(Object sceneTime, int frame) {}

    private record SplicedBezierPoint(int frame, Object sourcePoint) {}

    private record PreSampledInput(Object nativeParam, float constantValue, float[] samples) {}

    private record BakeSnapshot(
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
