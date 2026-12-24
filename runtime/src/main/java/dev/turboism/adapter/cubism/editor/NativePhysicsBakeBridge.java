package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorPhysicsBakeSelectorContract;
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
final class NativePhysicsBakeBridge {

    private static final String PARAMETER_ATTRIBUTE_PREFIX = "live2dParam_";
    private static final String PARAM_BREATH_ID = "ParamBreath";
    private static final String UNDO_LABEL = "Turboism: Bake Physics";
    private static final int NON_LOOP_SETTLE_TAIL_FRAMES = 100;
    private static final int MAX_TRACK_DEPTH = 64;
    private static final float STEP_EPSILON = 1e-6f;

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
    private static final String ALIAS_SEQ_COMPANION = "cubism.editor-model.mutable-sequence.companion";
    private static final String ALIAS_SEQ_OPTIMIZE = "cubism.editor-model.mutable-sequence.optimize-curve";
    private static final String ALIAS_SEQ_CLEAR = "cubism.editor-model.mutable-sequence.clear";
    private static final String ALIAS_SEQ_DOUBLE_VALUE = "cubism.editor-model.mutable-sequence.double-value";
    private static final String ALIAS_SEQ_SET_DOUBLE_AUTO =
            "cubism.editor-model.mutable-sequence.set-double-value-auto";
    private static final String ALIAS_SEQ_POINTS = "cubism.editor-model.mutable-sequence.points";
    private static final String ALIAS_SEQ_FORCE_UPDATE = "cubism.editor-model.mutable-sequence.force-update";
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

    private NativePhysicsBakeBridge() {}

    static PhysicsSettings.PhysicsBakeResult bake(
            final VerifiedMemberResolver resolver,
            final EditorParameterCombinedAccess.ModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final String identity,
            final Object modelSource,
            final Object model,
            final PhysicsSettings.PhysicsBakeRequest request) {
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(modelGuard, "modelGuard");
        Objects.requireNonNull(identity, "identity");
        Objects.requireNonNull(modelSource, "modelSource");
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(request, "request");

        if (!resolver.authorizesFeature(
                EditorPhysicsBakeSelectorContract.ADAPTER_SLICE_ID,
                EditorPhysicsBakeSelectorContract.CAPABILITY_ID,
                EditorPhysicsBakeSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Physics-to-animation baking is unavailable on Cubism " + resolver.cubismVersion() + ".");
        }

        return EditorHostThread.dispatch("Cubism physics bake", () -> {
            modelGuard.requireCurrent(identity, model);
            if (authoringCoordinator != null) {
                authoringCoordinator.requireNoAmbientTransaction("Physics bake");
            }
            return bakeOnEdt(resolver, modelSource, request);
        });
    }

    private static PhysicsSettings.PhysicsBakeResult bakeOnEdt(
            final VerifiedMemberResolver resolver,
            final Object modelSource,
            final PhysicsSettings.PhysicsBakeRequest request) {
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
        try {
            final Object renderTypeNormal = resolver.readStaticField(ALIAS_RENDER_TYPE_NORMAL);
            final Object simModel = resolver.invoke(ALIAS_MODEL_SOURCE_CREATE_INSTANCE, modelSource, renderTypeNormal);
            if (simModel == null) {
                throw new IllegalStateException("Cubism failed to create an isolated model instance for physics bake.");
            }

            final Object savedModelParams = resolver.invoke(ALIAS_MODEL_SAVE_PARAMS, simModel, new HashMap<>());
            try {
                final Object paramSet = resolver.invoke(ALIAS_MODEL_PARAM_SET, simModel);
                final ParamIndex paramIndex = indexParameters(resolver, paramSet);
                final List<ParameterId> outputParams =
                        resolveTargetOutputParameters(resolver, physicsSet, paramIndex, trackAttrs, request);

                final Map<ParameterId, double[]> simulated = runTwoLoopSimulation(
                        resolver,
                        physicsSet,
                        paramSet,
                        paramIndex,
                        trackAttrs,
                        outputParams,
                        fromFrame,
                        toFrame,
                        sceneFps,
                        effectivePhysicsFps,
                        loopMotion,
                        !request.includeBreath());

                return commitSingleUndo(
                        resolver,
                        target,
                        trackAttrs,
                        outputParams,
                        simulated,
                        fromFrame,
                        toFrame,
                        partialRange,
                        effectivePhysicsFps,
                        request);
            } finally {
                if (savedModelParams != null) {
                    resolver.invoke(ALIAS_MODEL_LOAD_PARAMS, simModel, savedModelParams);
                }
            }
        } finally {
            try {
                restorePlayheads(resolver, savedPlayheads);
            } finally {
                AnimationBakingBridge.exitBakeSession(sessionToken);
            }
        }
    }

    private static Map<ParameterId, double[]> runTwoLoopSimulation(
            final VerifiedMemberResolver resolver,
            final Object physicsSet,
            final Object paramSet,
            final ParamIndex paramIndex,
            final Map<ParameterId, FloatAttrBinding> trackAttrs,
            final List<ParameterId> outputParams,
            final int fromFrame,
            final int toFrame,
            final double sceneFps,
            final double physicsFps,
            final boolean loopMotion,
            final boolean excludeBreathParameter) {
        final Object gravity = resolver.invoke(ALIAS_PHYSICS_GRAVITY, physicsSet);
        final Object wind = resolver.invoke(ALIAS_PHYSICS_WIND, physicsSet);
        final Object engine = resolver.construct(ALIAS_PHYSICS_ENGINE_CREATE);
        final Object physicsCompanion = resolver.readStaticField(ALIAS_PHYSICS_CTRL_COMPANION);
        final Object noopCallback = resolver.readStaticField(ALIAS_PHYSICS_NOOP_CALLBACK);

        final int frameCount = toFrame - fromFrame + 1;
        final Map<ParameterId, double[]> recorded = new LinkedHashMap<>();
        for (final ParameterId outputParam : outputParams) {
            recorded.put(outputParam, new double[frameCount]);
        }

        final float dtScene = (float) (1.0 / sceneFps);
        final float dtPhysics = (float) (1.0 / physicsFps);
        final HashMap<Object, Float> outputMap = new HashMap<>();

        // Pass 1: settle pass (matches Cubism Editor native physics baker).
        final int settleEnd = loopMotion ? toFrame : toFrame + NON_LOOP_SETTLE_TAIL_FRAMES;
        float tScene = 0.0f;
        float tPhysics = 0.0f;
        for (int frame = fromFrame; frame <= settleEnd; frame++) {
            final int sampleFrame = (!loopMotion && frame > toFrame) ? fromFrame : frame;
            applyFrameInputParameters(resolver, paramIndex, trackAttrs, sampleFrame, excludeBreathParameter);
            tScene += dtScene;
            while (tPhysics + dtPhysics <= tScene + STEP_EPSILON) {
                tPhysics += dtPhysics;
                resolver.invoke(
                        ALIAS_PHYSICS_CTRL_STEP,
                        physicsCompanion,
                        engine,
                        physicsSet,
                        paramSet,
                        gravity,
                        wind,
                        dtPhysics,
                        noopCallback,
                        Boolean.FALSE,
                        outputMap,
                        null);
            }
        }

        // Pass 2: record pass carrying over settled pendulum state from Pass 1.
        tScene = 0.0f;
        tPhysics = 0.0f;
        for (int frame = fromFrame; frame <= toFrame; frame++) {
            applyFrameInputParameters(resolver, paramIndex, trackAttrs, frame, excludeBreathParameter);
            tScene += dtScene;
            while (tPhysics + dtPhysics <= tScene + STEP_EPSILON) {
                tPhysics += dtPhysics;
                resolver.invoke(
                        ALIAS_PHYSICS_CTRL_STEP,
                        physicsCompanion,
                        engine,
                        physicsSet,
                        paramSet,
                        gravity,
                        wind,
                        dtPhysics,
                        noopCallback,
                        Boolean.FALSE,
                        outputMap,
                        null);
            }
            final int index = frame - fromFrame;
            for (final ParameterId outputParam : outputParams) {
                final Object nativeParam = paramIndex.byId.get(outputParam);
                final double value = nativeParam == null
                        ? 0.0
                        : doubleValue(resolver.invoke(ALIAS_PARAM_VALUE, nativeParam), "physics output value");
                recorded.get(outputParam)[index] = value;
            }
        }
        return recorded;
    }

    private static void applyFrameInputParameters(
            final VerifiedMemberResolver resolver,
            final ParamIndex paramIndex,
            final Map<ParameterId, FloatAttrBinding> trackAttrs,
            final int frame,
            final boolean excludeBreathParameter) {
        for (final Map.Entry<ParameterId, Object> entry : paramIndex.byId.entrySet()) {
            final ParameterId paramId = entry.getKey();
            final Object nativeParam = entry.getValue();
            if (excludeBreathParameter && PARAM_BREATH_ID.equals(paramId.value())) {
                final float defaultVal = paramIndex.defaultsById.getOrDefault(paramId, 0.0f);
                resolver.invoke(ALIAS_PARAM_SET_VALUE, nativeParam, defaultVal);
                continue;
            }
            final FloatAttrBinding binding = trackAttrs.get(paramId);
            if (binding != null) {
                final double evaluated =
                        doubleValue(resolver.invoke(ALIAS_SEQ_DOUBLE_VALUE, binding.sequence, frame), "param value");
                resolver.invoke(ALIAS_PARAM_SET_VALUE, nativeParam, (float) evaluated);
            }
        }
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
        Optional<String> backupSceneGuid = Optional.empty();
        Optional<String> backupSceneName = Optional.empty();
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

                backupSceneGuid = Optional.of(guidValue(resolver, freshGuid, "backup scene guid"));
                backupSceneName = Optional.of(copyName);
            }

            // Snapshot every mutated output attribute into the same GroupUndo before mutating.
            for (final ParameterId paramId : outputParams) {
                final FloatAttrBinding binding = trackAttrs.get(paramId);
                final Object attrUndo = resolver.construct(ALIAS_SIMPLE_UNDO_CREATE, UNDO_LABEL, binding.attr, null);
                addUndoEntry(resolver, edit, attrUndo, completePack);
            }

            final Object seqCompanion = request.curveMode() == PhysicsSettings.CurveMode.OPTIMAL_CURVE
                    ? resolver.readStaticField(ALIAS_SEQ_COMPANION)
                    : null;

            for (final ParameterId paramId : outputParams) {
                final FloatAttrBinding binding = trackAttrs.get(paramId);
                final double[] values = simulated.get(paramId);
                final int pointCount = writeParameterRange(
                        resolver, binding, values, fromFrame, toFrame, partialRange, request.curveMode(), seqCompanion);
                keyframesByParameter.put(paramId, pointCount);
                totalKeyframesWritten += pointCount;
            }

            resolver.invoke(ALIAS_PACK_UPDATE_PROJECT, completePack);
            resolver.invoke(ALIAS_PACK_REPAINT, completePack, Boolean.TRUE);
            resolver.invoke(ALIAS_SCENE_DOC_UPDATE_MODIFIED, sceneDocument);
            completed = true;
        } finally {
            resolver.invoke(ALIAS_EDIT_END, editMode, Boolean.valueOf(!completed), null);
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

    /** Preserves keyframes outside partial bake bounds to avoid erasing user-authored curves. */
    private static int writeParameterRange(
            final VerifiedMemberResolver resolver,
            final FloatAttrBinding binding,
            final double[] values,
            final int fromFrame,
            final int toFrame,
            final boolean partialRange,
            final PhysicsSettings.CurveMode curveMode,
            final Object seqCompanion) {
        if (partialRange) {
            final int[] existingFrames = existingKeyframeFrames(resolver, binding.attr);
            boolean hasOutOfRange = false;
            for (final int frame : existingFrames) {
                if (frame < fromFrame || frame > toFrame) {
                    hasOutOfRange = true;
                    break;
                }
            }
            if (hasOutOfRange) {
                for (final int frame : existingFrames) {
                    if (frame >= fromFrame && frame <= toFrame) {
                        resolver.invoke(ALIAS_ATTR_REMOVE_VALUE_AUTO, binding.attr, frame);
                    }
                }
                for (int i = 0; i < values.length; i++) {
                    resolver.invoke(ALIAS_SEQ_SET_DOUBLE_AUTO, binding.sequence, fromFrame + i, values[i]);
                }
                resolver.invoke(ALIAS_SEQ_FORCE_UPDATE, binding.sequence);
                return values.length;
            }
        }
        resolver.invoke(ALIAS_SEQ_CLEAR, binding.sequence);
        for (int i = 0; i < values.length; i++) {
            resolver.invoke(ALIAS_SEQ_SET_DOUBLE_AUTO, binding.sequence, fromFrame + i, values[i]);
        }
        if (curveMode == PhysicsSettings.CurveMode.OPTIMAL_CURVE) {
            resolver.invoke(ALIAS_SEQ_OPTIMIZE, seqCompanion, binding.sequence, null);
        }
        resolver.invoke(ALIAS_SEQ_FORCE_UPDATE, binding.sequence);
        final Object rawPoints = resolver.invoke(ALIAS_SEQ_POINTS, binding.sequence);
        return rawPoints instanceof Object[] array ? array.length : values.length;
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

    private record TargetContext(String animationName, Object fileContent, Object sceneSource, Object trackSource) {}

    private record FloatAttrBinding(Object attr, Object sequence) {}

    private record ParamIndex(
            Map<ParameterId, Object> byId, Map<String, ParameterId> byGuid, Map<ParameterId, Float> defaultsById) {}

    private record PlayheadSnapshot(Object sceneTime, int frame) {}
}
