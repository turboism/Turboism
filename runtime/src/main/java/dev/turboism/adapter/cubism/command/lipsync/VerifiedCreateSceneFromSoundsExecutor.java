package dev.turboism.adapter.cubism.command.lipsync;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorModelTrackTarget;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.ui.host.EdtDispatch;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.swing.SwingUtilities;

/**
 * Headless executor for {@link EditorParameterizedCommand#CREATE_SCENE_FROM_SOUNDS}.
 *
 * <p>Builds scenes, mounts model and audio tracks, bakes lip-sync keyframes in memory using a
 * no-op progress monitor (avoiding modal dialogs, background polling threads, and audio hardware
 * lines), and commits both newly added {@code CResource_Linked_Sound} entries and
 * {@code CSceneDocument} instances inside a single atomic {@code GroupUndo} transaction with full
 * failure rollback and undo/redo support.
 */
public final class VerifiedCreateSceneFromSoundsExecutor {

    /** Alias for {@code CResourceManager.getRefList()}. */
    public static final String RESOURCE_MANAGER_REF_LIST = "cubism.editor-command.file.resource-manager.ref-list";
    /** Alias for {@code CResourceData.getRef()}. */
    public static final String RESOURCE_DATA_REF = "cubism.editor-command.file.resource-data.ref";
    /** Alias for {@code ACResource.getSrcFile()}. */
    public static final String RESOURCE_GET_SRC_FILE = "cubism.editor-command.file.resource.get-src-file";
    /** Alias for {@code CResourceGroup.remove(ACResourceEntry)}. */
    public static final String RESOURCE_GROUP_REMOVE = "cubism.editor-command.file.resource-group.remove";
    /** Alias for {@code CSceneSource.<init>(CAnimation, String)}. */
    public static final String SCENE_SOURCE_CREATE = "cubism.editor-command.file.scene-source.create";
    /** Alias for {@code CSceneSource.getRootTrack()}. */
    public static final String SCENE_SOURCE_ROOT_TRACK = "cubism.editor-command.file.scene-source.root-track";
    /** Alias for {@code CSceneSource.getCanvas()}. */
    public static final String SCENE_SOURCE_CANVAS = "cubism.editor-command.file.scene-source.canvas";
    /** Alias for {@code CImageCanvas.setPixelWidth(int)}. */
    public static final String IMAGE_CANVAS_SET_PIXEL_WIDTH = "cubism.editor-command.file.image-canvas.set-pixel-width";
    /** Alias for {@code CImageCanvas.setPixelHeight(int)}. */
    public static final String IMAGE_CANVAS_SET_PIXEL_HEIGHT =
            "cubism.editor-command.file.image-canvas.set-pixel-height";
    /** Alias for {@code CMvMovieInfo.setDuration(int)}. */
    public static final String MOVIE_INFO_SET_DURATION = "cubism.editor-command.file.movie-info.set-duration";
    /** Alias for {@code CMvMovieInfo.setWorkspaceEnd(int)}. */
    public static final String MOVIE_INFO_SET_WORKSPACE_END = "cubism.editor-command.file.movie-info.set-workspace-end";
    /** Alias for {@code CMvTrack_Live2DModel_Source.Companion}. */
    public static final String TRACK_LIVE2D_MODEL_COMPANION = "cubism.editor-command.file.track.live2d-model.companion";
    /** Alias for {@code CMvTrack_Live2DModel_Source.Companion.create(CSceneSource, File)}. */
    public static final String TRACK_LIVE2D_MODEL_CREATE = "cubism.editor-command.file.track.live2d-model.create";
    /** Alias for {@code CMvTrack_Group_Source.addChild(ICMvTrack_Source, int, boolean)}. */
    public static final String TRACK_GROUP_ADD_CHILD = "cubism.editor-command.file.track.group.add-child";
    /** Alias for {@code CMvTrack_JavaSoundTrack_Source} constructor. */
    public static final String TRACK_SOUND_CREATE = "cubism.editor-command.file.track.sound.create";
    /** Alias for {@code GVector2.<init>(float, float)}. */
    public static final String VECTOR2_CREATE = "cubism.editor-command.file.vector2.create";
    /** Alias for {@code ICMvTrack_Source.setDuration(int)}. */
    public static final String TRACK_SET_DURATION = "cubism.editor-command.file.track.set-duration";
    /** Alias for {@code ICMvTrack_Source.getEnd()}. */
    public static final String TRACK_END = "cubism.editor-command.file.track.end";
    /** Alias for {@code ICMvTrack_Source.getVisualEffect()}. */
    public static final String TRACK_VISUAL_EFFECT = "cubism.editor-command.file.track.visual-effect";
    /** Alias for {@code CMvEffect_VisualDefault.getAttrXY()}. */
    public static final String VISUAL_EFFECT_ATTR_XY = "cubism.editor-command.file.visual-effect.attr-xy";
    /** Alias for {@code CMvEffect_VisualDefault.getAttrAnchorXY()}. */
    public static final String VISUAL_EFFECT_ATTR_ANCHOR_XY = "cubism.editor-command.file.visual-effect.attr-anchor-xy";
    /** Alias for {@code CMvEffect_VisualDefault.getAttrScaleX()}. */
    public static final String VISUAL_EFFECT_ATTR_SCALE_X = "cubism.editor-command.file.visual-effect.attr-scale-x";
    /** Alias for {@code CMvEffect_VisualDefault.getAttrScaleY()}. */
    public static final String VISUAL_EFFECT_ATTR_SCALE_Y = "cubism.editor-command.file.visual-effect.attr-scale-y";
    /** Alias for {@code CMvAttrPt.getPoint(int)}. */
    public static final String ATTR_PT_GET_POINT = "cubism.editor-command.file.attr-pt.get-point";
    /** Alias for {@code CMvAttrPt.setValueAuto(int, Object)}. */
    public static final String ATTR_PT_SET_VALUE_AUTO = "cubism.editor-command.file.attr-pt.set-value-auto";
    /** Alias for the {@code CMvAttrF} class selector. */
    public static final String ATTR_F_CLASS = "cubism.editor-command.file.attr-f.class";
    /** Alias for {@code CMvAttrF.getValueData()}. */
    public static final String ATTR_F_GET_VALUE_DATA = "cubism.editor-command.file.attr-f.get-value-data";
    /** Alias for {@code CMvAttrF.getDoubleValue(int)}. */
    public static final String ATTR_F_GET_DOUBLE_VALUE = "cubism.editor-command.file.attr-f.get-double-value";
    /** Alias for {@code ICValueSequence.setBaseValue(double)}. */
    public static final String VALUE_SEQUENCE_SET_BASE_VALUE =
            "cubism.editor-command.file.value-sequence.set-base-value";
    /** Alias for {@code CMvTrack_Live2DModel_Source.getModel()}. */
    public static final String TRACK_LIVE2D_MODEL_MODEL = "cubism.editor-command.file.track.live2d-model.model";
    /** Alias for {@code CModelSource.getModelInfo()}. */
    public static final String MODEL_MODEL_INFO = "cubism.editor-command.file.model.model-info";
    /** Alias for {@code CModelInfo.getEffectParameterGroups()}. */
    public static final String MODEL_INFO_EFFECT_PARAMETER_GROUPS =
            "cubism.editor-command.file.model-info.effect-parameter-groups";
    /** Alias for {@code CEffectParameterGroups.getParameterGroup(EffectParameterType)}. */
    public static final String EFFECT_PARAMETER_GROUPS_GET =
            "cubism.editor-command.file.effect-parameter-groups.parameter-group";
    /** Alias for {@code EffectParameterType.LIPSYNC}. */
    public static final String EFFECT_PARAMETER_TYPE_LIPSYNC =
            "cubism.editor-command.file.effect-parameter-type.lipsync";
    /** Alias for {@code CMvTrack_Live2DModel_Source.getLipSyncEffect()}. */
    public static final String TRACK_LIVE2D_MODEL_LIPSYNC_EFFECT =
            "cubism.editor-command.file.track.live2d-model.lipsync-effect";
    /** Alias for {@code CMvEffect_LipSync.Companion}. */
    public static final String LIPSYNC_EFFECT_COMPANION = "cubism.editor-command.file.lipsync-effect.companion";
    /** Alias for {@code CMvEffect_LipSync.Companion.ATTR_SOUND_LEVEL}. */
    public static final String LIPSYNC_EFFECT_ATTR_SOUND_LEVEL =
            "cubism.editor-command.file.lipsync-effect.attr-sound-level";
    /** Alias for {@code ICMvEffect.getAttr(CAttrId)}. */
    public static final String EFFECT_GET_ATTR = "cubism.editor-command.file.effect.get-attr";
    /** Alias for the {@code CMutableSequence} class selector. */
    public static final String MUTABLE_SEQUENCE_CLASS = "cubism.editor-command.file.mutable-sequence.class";
    /** Alias for {@code CMutableSequence.removeDoubleValueAuto(int)}. */
    public static final String MUTABLE_SEQUENCE_REMOVE_DOUBLE_VALUE_AUTO =
            "cubism.editor-command.file.mutable-sequence.remove-double-value-auto";
    /** Alias for {@code CMutableSequence.setDoubleValueAuto(int, double)}. */
    public static final String MUTABLE_SEQUENCE_SET_DOUBLE_VALUE_AUTO =
            "cubism.editor-command.file.mutable-sequence.set-double-value-auto";
    /** Alias for {@code CMutableSequence.Companion}. */
    public static final String MUTABLE_SEQUENCE_COMPANION = "cubism.editor-command.file.mutable-sequence.companion";
    /** Alias for {@code CMutableSequence.Companion.optimizeCurve(CMutableSequence, IProgressMonitor)}. */
    public static final String MUTABLE_SEQUENCE_OPTIMIZE_CURVE =
            "cubism.editor-command.file.mutable-sequence.optimize-curve";
    /** Alias for the no-op progress monitor constructor. */
    public static final String NULL_PROGRESS_MONITOR_CREATE = "cubism.editor-command.file.null-progress-monitor.create";
    /** Alias for {@code CMvTrack_JavaSoundTrack_Source.getSoundLevel(IProgressMonitor)}. */
    public static final String SOUND_TRACK_GET_SOUND_LEVEL = "cubism.editor-command.file.sound-track.get-sound-level";
    /** Alias for {@code MovieSoundLevel.getLevel01(double)}. */
    public static final String MOVIE_SOUND_LEVEL_GET_LEVEL01 =
            "cubism.editor-command.file.movie-sound-level.get-level01";
    /** Undo label used for the single {@code GroupUndo} transaction. */
    public static final String CREATE_SCENE_FROM_SOUNDS_UNDO_LABEL = "Turboism Create Scene From Sounds";

    private static final String FILE_UNDO_FACTORY_CREATE = "cubism.editor-command.file.undo-factory.create";
    private static final int WORKER_QUEUE_CAPACITY = 16;
    private static final double DEFAULT_SCENE_FPS = 30.0;
    private static final String STAGE1_EDT_LABEL = "Cubism create scenes from sounds snapshot";
    private static final String STAGE3_EDT_LABEL = "Cubism create scenes from sounds commit";

    private static final class WorkerLaneHolder {
        static final Executor INSTANCE = RuntimeThreads.serialLane(
                WORKER_QUEUE_CAPACITY,
                RuntimeThreads.daemonThreads(
                        RuntimeThreads.THREAD_NAME_PREFIX + "-create-scene-from-sounds",
                        RuntimeThreads.contextClassLoader(VerifiedCreateSceneFromSoundsExecutor.class)));

        private WorkerLaneHolder() {}
    }

    @FunctionalInterface
    interface AudioPreSampler {
        OfflineWavLipSyncSampler.PreSampledAudio sample(File soundFile, double fps, boolean bakeLipSync)
                throws IOException;
    }

    private record CreateSceneSnapshot(
            String commandId,
            GeneratedCreateSceneFromSoundsCallSites sites,
            List<File> soundFiles,
            Object sceneDoc,
            Object content,
            Object animation,
            Object editMode,
            Object undoFactory,
            Object modelCompanion,
            Object lipSyncEnum,
            Object resourceManager,
            Object rootGroup,
            Object sourceModelTrack,
            File modelSrcFile,
            int sceneWidth,
            int sceneHeight,
            double sceneFps,
            boolean lipSyncConfigured) {}

    private record Stage1Outcome(EditorCommandResult immediateResult, CreateSceneSnapshot snapshot) {
        static Stage1Outcome immediate(final EditorCommandResult result) {
            return new Stage1Outcome(result, null);
        }

        static Stage1Outcome ready(final CreateSceneSnapshot snapshot) {
            return new Stage1Outcome(null, snapshot);
        }
    }

    private static final String[] REQUIRED_ALIASES = {
        "cubism.editor-command.file.animation.current-scene",
        "cubism.editor-command.file.animation.resource-manager",
        "cubism.editor-command.file.resource-manager.get-resource-for",
        "cubism.editor-command.file.resource-manager.root-group",
        RESOURCE_MANAGER_REF_LIST,
        RESOURCE_DATA_REF,
        "cubism.editor-command.file.resource.linked-sound",
        "cubism.editor-command.file.resource.linked-sound-create",
        RESOURCE_GET_SRC_FILE,
        "cubism.editor-command.file.resource-group.add",
        RESOURCE_GROUP_REMOVE,
        "cubism.editor-command.file.scene.all-tracks",
        "cubism.editor-command.file.scene.movie-info",
        "cubism.editor-command.file.movie-info.fps",
        MOVIE_INFO_SET_DURATION,
        MOVIE_INFO_SET_WORKSPACE_END,
        "cubism.editor-command.file.media.scene-width",
        "cubism.editor-command.file.media.scene-height",
        "cubism.editor-command.file.media.sound-track.start-frame",
        "cubism.editor-command.file.media.track.start",
        "cubism.editor-command.file.media.track.duration",
        "cubism.editor-command.file.track.live2d-model",
        "cubism.editor-command.file.track.resource-ref",
        TRACK_LIVE2D_MODEL_COMPANION,
        TRACK_LIVE2D_MODEL_CREATE,
        TRACK_GROUP_ADD_CHILD,
        TRACK_SOUND_CREATE,
        VECTOR2_CREATE,
        TRACK_SET_DURATION,
        TRACK_END,
        TRACK_VISUAL_EFFECT,
        VISUAL_EFFECT_ATTR_XY,
        VISUAL_EFFECT_ATTR_ANCHOR_XY,
        VISUAL_EFFECT_ATTR_SCALE_X,
        VISUAL_EFFECT_ATTR_SCALE_Y,
        ATTR_PT_GET_POINT,
        ATTR_PT_SET_VALUE_AUTO,
        ATTR_F_CLASS,
        ATTR_F_GET_VALUE_DATA,
        ATTR_F_GET_DOUBLE_VALUE,
        VALUE_SEQUENCE_SET_BASE_VALUE,
        TRACK_LIVE2D_MODEL_MODEL,
        MODEL_MODEL_INFO,
        MODEL_INFO_EFFECT_PARAMETER_GROUPS,
        EFFECT_PARAMETER_GROUPS_GET,
        EFFECT_PARAMETER_TYPE_LIPSYNC,
        TRACK_LIVE2D_MODEL_LIPSYNC_EFFECT,
        LIPSYNC_EFFECT_COMPANION,
        LIPSYNC_EFFECT_ATTR_SOUND_LEVEL,
        EFFECT_GET_ATTR,
        MUTABLE_SEQUENCE_CLASS,
        MUTABLE_SEQUENCE_REMOVE_DOUBLE_VALUE_AUTO,
        MUTABLE_SEQUENCE_SET_DOUBLE_VALUE_AUTO,
        MUTABLE_SEQUENCE_COMPANION,
        MUTABLE_SEQUENCE_OPTIMIZE_CURVE,
        NULL_PROGRESS_MONITOR_CREATE,
        SOUND_TRACK_GET_SOUND_LEVEL,
        MOVIE_SOUND_LEVEL_GET_LEVEL01,
        SCENE_SOURCE_CREATE,
        SCENE_SOURCE_ROOT_TRACK,
        SCENE_SOURCE_CANVAS,
        IMAGE_CANVAS_SET_PIXEL_WIDTH,
        IMAGE_CANVAS_SET_PIXEL_HEIGHT,
        "cubism.editor-command.file.animation-content.add-scene",
        "cubism.editor-command.file.animation-content.scene-docs",
        "cubism.editor-command.file.animation-content.delete-scene",
        "cubism.editor-command.file.animation-content.complete-pack",
        "cubism.editor-command.file.complete-pack.update-manager",
        "cubism.editor-command.file.update-manager.update-scene",
        "cubism.editor-command.file.animation-content.update-last-modified",
        "cubism.editor-command.file.scene-doc.edit-mode",
        "cubism.editor-command.file.scene-edit-mode.is-editing",
        "cubism.editor-command.file.scene-edit-mode.begin-edit",
        "cubism.editor-command.file.scene-edit-mode.end-edit",
        "cubism.editor-command.file.group-undo.add-edit",
        "cubism.editor-command.file.undo-factory.instance",
        FILE_UNDO_FACTORY_CREATE
    };

    private final Supplier<VerifiedMemberResolver> resolverSupplier;
    private final BooleanSupplier hasSceneAnimationAliases;
    private final Predicate<String[]> hasAllAliases;
    private final Supplier<Object> activeSceneDocument;
    private final Function<Object, Object> animationContentForSceneDoc;
    private final Supplier<Object> activeAnimation;
    private final Function<EditorModelTrackTarget, Object> resolveLive2DModelTrack;
    private volatile GeneratedCreateSceneFromSoundsCallSites callSites;

    /**
     * Creates a headless executor for creating scenes from audio files.
     *
     * @param resolverSupplier supplier for the verified host member resolver
     * @param hasSceneAnimationAliases supplier returning whether base scene/animation aliases are available
     * @param hasAllAliases predicate checking whether all required aliases are verified
     * @param activeSceneDocument supplier returning the active {@code CSceneDocument}, or {@code null}
     * @param animationContentForSceneDoc function resolving {@code CAnimationFileContent} for a scene document
     * @param activeAnimation supplier returning the active {@code CAnimation}, or {@code null}
     * @param resolveLive2DModelTrack function resolving the target {@code CMvTrack_Live2DModel_Source}
     */
    public VerifiedCreateSceneFromSoundsExecutor(
            final Supplier<VerifiedMemberResolver> resolverSupplier,
            final BooleanSupplier hasSceneAnimationAliases,
            final Predicate<String[]> hasAllAliases,
            final Supplier<Object> activeSceneDocument,
            final Function<Object, Object> animationContentForSceneDoc,
            final Supplier<Object> activeAnimation,
            final Function<EditorModelTrackTarget, Object> resolveLive2DModelTrack) {
        this.resolverSupplier = Objects.requireNonNull(resolverSupplier, "resolverSupplier");
        this.hasSceneAnimationAliases = Objects.requireNonNull(hasSceneAnimationAliases, "hasSceneAnimationAliases");
        this.hasAllAliases = Objects.requireNonNull(hasAllAliases, "hasAllAliases");
        this.activeSceneDocument = Objects.requireNonNull(activeSceneDocument, "activeSceneDocument");
        this.animationContentForSceneDoc =
                Objects.requireNonNull(animationContentForSceneDoc, "animationContentForSceneDoc");
        this.activeAnimation = Objects.requireNonNull(activeAnimation, "activeAnimation");
        this.resolveLive2DModelTrack = Objects.requireNonNull(resolveLive2DModelTrack, "resolveLive2DModelTrack");
    }

    private GeneratedCreateSceneFromSoundsCallSites handles() {
        GeneratedCreateSceneFromSoundsCallSites existing = callSites;
        if (existing != null) {
            return existing;
        }
        synchronized (this) {
            existing = callSites;
            if (existing == null) {
                existing = GeneratedCreateSceneFromSoundsCallSites.bind(resolverSupplier.get());
                callSites = existing;
            }
            return existing;
        }
    }

    /**
     * Creates one scene per audio file using a strictly event-driven three-stage pipeline:
     * Stage 1 validates parameters and snapshots active document context on the EDT, Stage 2
     * decodes audio and pre-samples even-frame lip-sync levels on a dedicated background serial
     * daemon lane, and Stage 3 re-validates context and commits all resources and scenes in a
     * single atomic {@code GroupUndo} transaction on the EDT.
     *
     * @param soundFiles ordered non-empty list of audio files to turn into scenes
     * @param targetModelName optional model track name to copy and bind into each created scene
     * @return command execution result describing success, rejection, unavailability, invalid state, or failure
     */
    public EditorCommandResult execute(final List<File> soundFiles, final Optional<String> targetModelName) {
        return execute(
                soundFiles, targetModelName, WorkerLaneHolder.INSTANCE, OfflineWavLipSyncSampler::decodeAndPreSample);
    }

    EditorCommandResult execute(
            final List<File> soundFiles,
            final Optional<String> targetModelName,
            final Executor workerExecutor,
            final AudioPreSampler preSampler) {
        final String commandId = EditorParameterizedCommand.CREATE_SCENE_FROM_SOUNDS.id();
        if (SwingUtilities.isEventDispatchThread()) {
            final Stage1Outcome stage1 = captureSnapshotOnEdt(soundFiles, targetModelName);
            if (stage1.immediateResult() != null) {
                return stage1.immediateResult();
            }
            final CreateSceneSnapshot snapshot = stage1.snapshot();
            final List<OfflineWavLipSyncSampler.PreSampledAudio> preSampled;
            try {
                preSampled = CompletableFuture.supplyAsync(
                                () -> preSampleAudioBatchOffEdt(snapshot, preSampler), workerExecutor)
                        .get();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId);
            } catch (ExecutionException | RuntimeException failure) {
                return new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId);
            }
            return commitPreSampledOnEdt(snapshot, preSampled);
        }
        final CompletableFuture<EditorCommandResult> future =
                executeAsync(soundFiles, targetModelName, workerExecutor, preSampler);
        try {
            return future.get();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            future.cancel(false);
            return new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId);
        } catch (ExecutionException | CancellationException failure) {
            return new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId);
        }
    }

    /**
     * Strictly event-driven asynchronous entry point for {@code CREATE_SCENE_FROM_SOUNDS}:
     * Stage 1 snapshots on the EDT, Stage 2 decodes and pre-samples audio on the background
     * serial daemon lane, and Stage 3 commits atomically via callback dispatch to the Swing EDT.
     *
     * @param soundFiles ordered non-empty list of audio files to turn into scenes
     * @param targetModelName optional model track name to copy and bind into each created scene
     * @return future completing with the {@link EditorCommandResult}
     */
    public CompletableFuture<EditorCommandResult> executeAsync(
            final List<File> soundFiles, final Optional<String> targetModelName) {
        return executeAsync(soundFiles, targetModelName, WorkerLaneHolder.INSTANCE);
    }

    /**
     * Strictly event-driven asynchronous entry point using the supplied background {@code workerExecutor}
     * for Stage 2 audio decoding and pre-sampling.
     *
     * @param soundFiles ordered non-empty list of audio files to turn into scenes
     * @param targetModelName optional model track name to copy and bind into each created scene
     * @param workerExecutor background executor used to run Stage 2 off the Swing EDT
     * @return future completing with the {@link EditorCommandResult}
     */
    public CompletableFuture<EditorCommandResult> executeAsync(
            final List<File> soundFiles, final Optional<String> targetModelName, final Executor workerExecutor) {
        return executeAsync(soundFiles, targetModelName, workerExecutor, OfflineWavLipSyncSampler::decodeAndPreSample);
    }

    CompletableFuture<EditorCommandResult> executeAsync(
            final List<File> soundFiles,
            final Optional<String> targetModelName,
            final Executor workerExecutor,
            final AudioPreSampler preSampler) {
        Objects.requireNonNull(workerExecutor, "workerExecutor");
        Objects.requireNonNull(preSampler, "preSampler");
        final String commandId = EditorParameterizedCommand.CREATE_SCENE_FROM_SOUNDS.id();
        final Stage1Outcome stage1;
        try {
            stage1 = EdtDispatch.call(STAGE1_EDT_LABEL, () -> captureSnapshotOnEdt(soundFiles, targetModelName));
        } catch (RuntimeException failure) {
            return CompletableFuture.completedFuture(
                    new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId));
        }
        if (stage1.immediateResult() != null) {
            return CompletableFuture.completedFuture(stage1.immediateResult());
        }
        final CreateSceneSnapshot snapshot = stage1.snapshot();
        final CompletableFuture<List<OfflineWavLipSyncSampler.PreSampledAudio>> sampleFuture;
        try {
            sampleFuture = CompletableFuture.supplyAsync(
                    () -> preSampleAudioBatchOffEdt(snapshot, preSampler), workerExecutor);
        } catch (RuntimeException rejected) {
            return CompletableFuture.completedFuture(
                    new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId));
        }
        final CompletableFuture<EditorCommandResult> resultFuture = new CompletableFuture<>();
        sampleFuture.whenComplete((preSampled, failure) -> {
            if (failure != null) {
                resultFuture.complete(new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId));
                return;
            }
            EdtDispatch.postDeferred(STAGE3_EDT_LABEL, () -> {
                if (resultFuture.isCancelled()) {
                    return;
                }
                try {
                    resultFuture.complete(commitPreSampledOnEdt(snapshot, preSampled));
                } catch (final Throwable commitFailure) {
                    FatalErrors.rethrowIfFatal(commitFailure);
                    resultFuture.complete(new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId));
                }
            });
        });
        resultFuture.whenComplete((ignored, failure) -> {
            if (resultFuture.isCancelled()) {
                sampleFuture.cancel(false);
            }
        });
        return resultFuture;
    }

    private Stage1Outcome captureSnapshotOnEdt(final List<File> soundFiles, final Optional<String> targetModelName) {
        final String commandId = EditorParameterizedCommand.CREATE_SCENE_FROM_SOUNDS.id();
        if (soundFiles == null || soundFiles.isEmpty() || soundFiles.stream().anyMatch(Objects::isNull)) {
            return Stage1Outcome.immediate(new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId));
        }
        if (!hasSceneAnimationAliases.getAsBoolean() || !hasAllAliases.test(REQUIRED_ALIASES)) {
            return Stage1Outcome.immediate(new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, commandId));
        }
        final GeneratedCreateSceneFromSoundsCallSites sites;
        try {
            sites = handles();
        } catch (VerifiedAccessException failure) {
            return Stage1Outcome.immediate(new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, commandId));
        }

        final Object sceneDoc = activeSceneDocument.get();
        if (sceneDoc == null) {
            return Stage1Outcome.immediate(
                    new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId));
        }
        final Object content = animationContentForSceneDoc.apply(sceneDoc);
        if (content == null) {
            return Stage1Outcome.immediate(
                    new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId));
        }
        final Object animation = activeAnimation.get();
        if (animation == null) {
            return Stage1Outcome.immediate(
                    new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId));
        }
        final Object editMode = sites.sceneDocEditMode().invoke(sceneDoc);
        if (editMode == null) {
            return Stage1Outcome.immediate(new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId));
        }
        if (Boolean.TRUE.equals(sites.sceneEditModeIsEditing().invoke(editMode))) {
            return Stage1Outcome.immediate(
                    new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId));
        }
        final Object undoFactory = sites.undoFactoryInstance().readStatic();
        final Object modelCompanion = sites.trackLive2DModelCompanion().readStatic();
        final Object lipSyncEnum = sites.effectParameterTypeLipSync().readStatic();
        if (undoFactory == null || modelCompanion == null || lipSyncEnum == null) {
            return Stage1Outcome.immediate(new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, commandId));
        }

        final Object resourceManager = sites.animationResourceManager().invoke(animation);
        if (resourceManager == null) {
            return Stage1Outcome.immediate(
                    new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId));
        }
        final Object rootGroup = sites.resourceManagerRootGroup().invoke(resourceManager);
        if (rootGroup == null) {
            return Stage1Outcome.immediate(
                    new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId));
        }
        final EditorModelTrackTarget target = targetModelName.isPresent()
                ? EditorModelTrackTarget.byId(targetModelName.get())
                : EditorModelTrackTarget.first();
        final Object sourceModelTrack = resolveLive2DModelTrack.apply(target);
        if (sourceModelTrack == null) {
            return Stage1Outcome.immediate(
                    new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId));
        }
        final Object linkedModel = sites.trackResourceRef().invoke(sourceModelTrack);
        if (linkedModel == null) {
            return Stage1Outcome.immediate(
                    new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId));
        }
        final Object rawModelSrcFile = sites.resourceGetSrcFile().invoke(linkedModel);
        if (!(rawModelSrcFile instanceof File modelSrcFile)) {
            return Stage1Outcome.immediate(
                    new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId));
        }
        final Object rawWidth = sites.mediaSceneWidth().invoke(sceneDoc);
        final Object rawHeight = sites.mediaSceneHeight().invoke(sceneDoc);
        if (!(rawWidth instanceof Number widthNum) || !(rawHeight instanceof Number heightNum)) {
            return Stage1Outcome.immediate(
                    new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId));
        }
        final int sceneWidth = widthNum.intValue();
        final int sceneHeight = heightNum.intValue();
        final double sceneFps = snapshotSceneFps(sites, animation);
        final boolean lipSyncConfigured = hasLipSyncParameters(sites, lipSyncEnum, sourceModelTrack);
        return Stage1Outcome.ready(new CreateSceneSnapshot(
                commandId,
                sites,
                List.copyOf(soundFiles),
                sceneDoc,
                content,
                animation,
                editMode,
                undoFactory,
                modelCompanion,
                lipSyncEnum,
                resourceManager,
                rootGroup,
                sourceModelTrack,
                modelSrcFile,
                sceneWidth,
                sceneHeight,
                sceneFps,
                lipSyncConfigured));
    }

    private static List<OfflineWavLipSyncSampler.PreSampledAudio> preSampleAudioBatchOffEdt(
            final CreateSceneSnapshot snapshot, final AudioPreSampler preSampler) {
        final List<OfflineWavLipSyncSampler.PreSampledAudio> results =
                new ArrayList<>(snapshot.soundFiles().size());
        for (final File soundFile : snapshot.soundFiles()) {
            try {
                final OfflineWavLipSyncSampler.PreSampledAudio sampled =
                        preSampler.sample(soundFile, snapshot.sceneFps(), snapshot.lipSyncConfigured());
                if (sampled == null) {
                    throw new IllegalStateException("Audio pre-sampler returned null for " + soundFile);
                }
                results.add(sampled);
            } catch (IOException ioFailure) {
                throw new UncheckedIOException(ioFailure);
            }
        }
        return List.copyOf(results);
    }

    private EditorCommandResult commitPreSampledOnEdt(
            final CreateSceneSnapshot snapshot, final List<OfflineWavLipSyncSampler.PreSampledAudio> preSampled) {
        final String commandId = snapshot.commandId();
        if (!isSnapshotContextStillValid(snapshot)) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final GeneratedCreateSceneFromSoundsCallSites sites = snapshot.sites();
        final Object content = snapshot.content();
        final Object animation = snapshot.animation();
        final Object editMode = snapshot.editMode();
        final Object resourceManager = snapshot.resourceManager();
        final Object rootGroup = snapshot.rootGroup();
        final List<File> soundFiles = snapshot.soundFiles();

        final Set<Object> existingSceneDocs = snapshotSceneDocs(sites, content);
        final Set<Object> existingResourceEntries = snapshotResourceEntries(sites, resourceManager);
        boolean editBegun = false;
        try {
            final Object groupUndo =
                    sites.sceneEditModeBeginEdit().invoke(editMode, CREATE_SCENE_FROM_SOUNDS_UNDO_LABEL);
            if (groupUndo == null) {
                return new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId);
            }
            editBegun = true;

            final List<Object> resolvedSoundResources = new ArrayList<>(soundFiles.size());
            final List<Object> newlyCreatedSoundResources = new ArrayList<>();
            final Map<File, Object> batchCreatedByFile = new LinkedHashMap<>();
            for (final File soundFile : soundFiles) {
                final Object existing = sites.resourceManagerGetResourceFor().invoke(resourceManager, soundFile);
                final Object soundResource;
                if (existing != null && sites.resourceLinkedSoundClass().isInstance(existing)) {
                    soundResource = existing;
                } else if (batchCreatedByFile.containsKey(soundFile)) {
                    soundResource = batchCreatedByFile.get(soundFile);
                } else {
                    soundResource = sites.resourceLinkedSoundCreate().construct(soundFile);
                    if (soundResource == null) {
                        throw new IllegalStateException("CResource_Linked_Sound constructor returned null");
                    }
                    sites.resourceGroupAdd().invoke(rootGroup, soundResource, -1);
                    newlyCreatedSoundResources.add(soundResource);
                    batchCreatedByFile.put(soundFile, soundResource);
                }
                resolvedSoundResources.add(soundResource);
            }

            final List<Object> builtScenes = new ArrayList<>(resolvedSoundResources.size());
            for (int i = 0; i < resolvedSoundResources.size(); i++) {
                final File soundFile = soundFiles.get(i);
                final Object soundResource = resolvedSoundResources.get(i);
                final Object sceneSource = buildSceneForSound(
                        sites,
                        animation,
                        snapshot.modelCompanion(),
                        snapshot.lipSyncEnum(),
                        snapshot.modelSrcFile(),
                        snapshot.sourceModelTrack(),
                        soundFile,
                        soundResource,
                        preSampled.get(i),
                        snapshot.sceneWidth(),
                        snapshot.sceneHeight());
                builtScenes.add(sceneSource);
            }

            final List<Object> immutableNewSoundResources = List.copyOf(newlyCreatedSoundResources);
            final List<Object> immutableBuiltScenes = List.copyOf(builtScenes);
            addBuiltScenes(sites, content, immutableBuiltScenes);

            final List<Object> trackedAddedDocs =
                    new ArrayList<>(collectAddedSceneDocs(sites, content, existingSceneDocs));
            final List<Object> trackedAddedResourceEntries =
                    new ArrayList<>(collectAddedResourceEntries(sites, resourceManager, existingResourceEntries));

            final Runnable undoAction = () -> {
                for (int i = trackedAddedDocs.size() - 1; i >= 0; i--) {
                    sites.animationContentDeleteScene().invoke(content, trackedAddedDocs.get(i));
                }
                trackedAddedDocs.clear();
                for (int i = trackedAddedResourceEntries.size() - 1; i >= 0; i--) {
                    sites.resourceGroupRemove().invoke(rootGroup, trackedAddedResourceEntries.get(i));
                }
                trackedAddedResourceEntries.clear();
            };

            final Runnable redoAction = () -> {
                final Set<Object> beforeRedoResources = snapshotResourceEntries(sites, resourceManager);
                for (final Object soundResource : immutableNewSoundResources) {
                    sites.resourceGroupAdd().invoke(rootGroup, soundResource, -1);
                }
                trackedAddedResourceEntries.clear();
                trackedAddedResourceEntries.addAll(
                        collectAddedResourceEntries(sites, resourceManager, beforeRedoResources));

                final Set<Object> beforeRedoDocs = snapshotSceneDocs(sites, content);
                addBuiltScenes(sites, content, immutableBuiltScenes);
                trackedAddedDocs.clear();
                trackedAddedDocs.addAll(collectAddedSceneDocs(sites, content, beforeRedoDocs));
            };

            final VerifiedMemberResolver resolver = resolverSupplier.get();
            final Object redoProxy = resolver.createFunctionalArgumentProxy(FILE_UNDO_FACTORY_CREATE, 2, ignored -> {
                redoAction.run();
                return null;
            });
            final Object undoProxy = resolver.createFunctionalArgumentProxy(FILE_UNDO_FACTORY_CREATE, 3, ignored -> {
                undoAction.run();
                return null;
            });
            final Object updatedProxy = resolver.createFunctionalArgumentProxy(FILE_UNDO_FACTORY_CREATE, 4, ignored -> {
                refreshAnimationScenesAndDirty(sites, content);
                return null;
            });

            final Object undoable = sites.undoFactoryCreate()
                    .invoke(
                            snapshot.undoFactory(),
                            CREATE_SCENE_FROM_SOUNDS_UNDO_LABEL,
                            Boolean.FALSE,
                            redoProxy,
                            undoProxy,
                            updatedProxy);
            if (undoable == null) {
                throw new IllegalStateException("Animation undo factory returned null undoable");
            }
            final Object accepted = sites.groupUndoAddEdit().invoke(groupUndo, undoable, Boolean.TRUE);
            if (!Boolean.TRUE.equals(accepted)) {
                throw new IllegalStateException("Undo group rejected edit: " + CREATE_SCENE_FROM_SOUNDS_UNDO_LABEL);
            }

            final Object ended = sites.sceneEditModeEndEdit().invoke(editMode, Boolean.FALSE, null);
            if (!Boolean.TRUE.equals(ended)) {
                throw new IllegalStateException("Animation endEdit did not commit undo group");
            }
            editBegun = false;
            refreshAnimationScenesAndDirty(sites, content);
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, commandId);
        } catch (RuntimeException failure) {
            rollbackAddedSceneDocs(sites, content, existingSceneDocs);
            rollbackAddedResourceEntries(sites, resourceManager, rootGroup, existingResourceEntries);
            if (editBegun) {
                cancelOpenAnimationEdit(sites, editMode);
            }
            return new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId);
        }
    }

    private boolean isSnapshotContextStillValid(final CreateSceneSnapshot snapshot) {
        final Object currentSceneDoc = activeSceneDocument.get();
        if (currentSceneDoc != snapshot.sceneDoc()) {
            return false;
        }
        if (animationContentForSceneDoc.apply(currentSceneDoc) != snapshot.content()) {
            return false;
        }
        if (activeAnimation.get() != snapshot.animation()) {
            return false;
        }
        final Object currentEditMode = snapshot.sites().sceneDocEditMode().invoke(currentSceneDoc);
        if (currentEditMode != snapshot.editMode()) {
            return false;
        }
        return !Boolean.TRUE.equals(snapshot.sites().sceneEditModeIsEditing().invoke(currentEditMode));
    }

    private static double snapshotSceneFps(
            final GeneratedCreateSceneFromSoundsCallSites sites, final Object animation) {
        final Object currentScene = sites.animationCurrentScene().invoke(animation);
        if (currentScene == null) {
            return DEFAULT_SCENE_FPS;
        }
        final Object movieInfo = sites.sceneMovieInfo().invoke(currentScene);
        if (movieInfo == null) {
            return DEFAULT_SCENE_FPS;
        }
        final Object rawFps = sites.movieInfoFps().invoke(movieInfo);
        if (rawFps instanceof Number fpsNum && Double.isFinite(fpsNum.doubleValue()) && fpsNum.doubleValue() > 0.0) {
            return fpsNum.doubleValue();
        }
        return DEFAULT_SCENE_FPS;
    }

    private static boolean hasLipSyncParameters(
            final GeneratedCreateSceneFromSoundsCallSites sites, final Object lipSyncEnum, final Object modelTrack) {
        final Object model = sites.trackLive2DModelModel().invoke(modelTrack);
        if (model == null) {
            return false;
        }
        final Object modelInfo = sites.modelModelInfo().invoke(model);
        if (modelInfo == null) {
            return false;
        }
        final Object effectParamGroups = sites.modelInfoEffectParameterGroups().invoke(modelInfo);
        if (effectParamGroups == null) {
            return false;
        }
        final Object rawLipSyncParams = sites.effectParameterGroupsGet().invoke(effectParamGroups, lipSyncEnum);
        return rawLipSyncParams instanceof List<?> lipSyncParams && !lipSyncParams.isEmpty();
    }

    private Object buildSceneForSound(
            final GeneratedCreateSceneFromSoundsCallSites sites,
            final Object animation,
            final Object modelCompanion,
            final Object lipSyncEnum,
            final File modelSrcFile,
            final Object sourceModelTrack,
            final File soundFile,
            final Object soundResource,
            final OfflineWavLipSyncSampler.PreSampledAudio preSampled,
            final int sceneWidth,
            final int sceneHeight) {
        final Object rawSoundSrcFile = sites.resourceGetSrcFile().invoke(soundResource);
        final File effectiveSoundFile = rawSoundSrcFile instanceof File f ? f : soundFile;
        final String sceneName = stripExtension(effectiveSoundFile.getName());

        final Object sceneSource = sites.sceneSourceCreate().construct(animation, sceneName);
        if (sceneSource == null) {
            throw new IllegalStateException("CSceneSource constructor returned null");
        }
        final Object rootTrack = sites.sceneSourceRootTrack().invoke(sceneSource);
        final Object movieInfo = sites.sceneMovieInfo().invoke(sceneSource);
        final Object canvas = sites.sceneSourceCanvas().invoke(sceneSource);
        if (rootTrack == null || movieInfo == null || canvas == null) {
            throw new IllegalStateException("CSceneSource missing rootTrack, movieInfo, or canvas");
        }

        final Object newModelTrack = sites.trackLive2DModelCreate().invoke(modelCompanion, sceneSource, modelSrcFile);
        if (newModelTrack == null) {
            throw new IllegalStateException("CMvTrack_Live2DModel_Source factory returned null");
        }
        copyVisualTransform(sites, sourceModelTrack, newModelTrack);
        sites.trackGroupAddChild().invoke(rootTrack, newModelTrack, -1, Boolean.TRUE);

        final Object zeroVec = sites.vector2Create().construct(0.0f, 0.0f);
        if (zeroVec == null) {
            throw new IllegalStateException("GVector2 constructor returned null");
        }
        final Object soundTrack =
                sites.trackSoundCreate().construct(sceneSource, sceneName, soundResource, movieInfo, zeroVec);
        if (soundTrack == null) {
            throw new IllegalStateException("CMvTrack_JavaSoundTrack_Source constructor returned null");
        }
        sites.trackGroupAddChild().invoke(rootTrack, soundTrack, 0, Boolean.TRUE);

        bakeLipSyncIfConfigured(sites, lipSyncEnum, newModelTrack, soundTrack, movieInfo, preSampled);

        final Object rawDuration = sites.mediaTrackDuration().invoke(soundTrack);
        if (!(rawDuration instanceof Number durationNum)) {
            throw new IllegalStateException("Sound track duration is not a Number: " + rawDuration);
        }
        final int duration = durationNum.intValue();
        sites.trackSetDuration().invoke(newModelTrack, duration);
        sites.movieInfoSetDuration().invoke(movieInfo, duration);
        sites.movieInfoSetWorkspaceEnd().invoke(movieInfo, duration);
        sites.imageCanvasSetPixelWidth().invoke(canvas, sceneWidth);
        sites.imageCanvasSetPixelHeight().invoke(canvas, sceneHeight);
        return sceneSource;
    }

    private void copyVisualTransform(
            final GeneratedCreateSceneFromSoundsCallSites sites,
            final Object sourceModelTrack,
            final Object targetModelTrack) {
        final Object targetVisual = sites.trackVisualEffect().invoke(targetModelTrack);
        final Object sourceVisual = sites.trackVisualEffect().invoke(sourceModelTrack);
        if (targetVisual == null || sourceVisual == null) {
            return;
        }
        final Object targetAttrXY = sites.visualEffectAttrXY().invoke(targetVisual);
        final Object sourceAttrXY = sites.visualEffectAttrXY().invoke(sourceVisual);
        if (targetAttrXY != null && sourceAttrXY != null) {
            final Object point = sites.attrPtGetPoint().invoke(sourceAttrXY, 0);
            if (point != null) {
                sites.attrPtSetValueAuto().invoke(targetAttrXY, 0, point);
            }
        }
        final Object targetAnchorXY = sites.visualEffectAttrAnchorXY().invoke(targetVisual);
        final Object sourceAnchorXY = sites.visualEffectAttrAnchorXY().invoke(sourceVisual);
        if (targetAnchorXY != null && sourceAnchorXY != null) {
            final Object point = sites.attrPtGetPoint().invoke(sourceAnchorXY, 0);
            if (point != null) {
                sites.attrPtSetValueAuto().invoke(targetAnchorXY, 0, point);
            }
        }
        copyScaleBaseValue(
                sites,
                sites.visualEffectAttrScaleX().invoke(sourceVisual),
                sites.visualEffectAttrScaleX().invoke(targetVisual));
        copyScaleBaseValue(
                sites,
                sites.visualEffectAttrScaleY().invoke(sourceVisual),
                sites.visualEffectAttrScaleY().invoke(targetVisual));
    }

    private void copyScaleBaseValue(
            final GeneratedCreateSceneFromSoundsCallSites sites,
            final Object sourceScaleAttr,
            final Object targetScaleAttr) {
        if (sourceScaleAttr == null || targetScaleAttr == null) {
            return;
        }
        final Object targetSeq = sites.attrFGetValueData().invoke(targetScaleAttr);
        if (targetSeq == null) {
            return;
        }
        final Object rawScale = sites.attrFGetDoubleValue().invoke(sourceScaleAttr, 0);
        if (rawScale instanceof Number scaleNum) {
            sites.valueSequenceSetBaseValue().invoke(targetSeq, scaleNum.doubleValue());
        }
    }

    private void bakeLipSyncIfConfigured(
            final GeneratedCreateSceneFromSoundsCallSites sites,
            final Object lipSyncEnum,
            final Object modelTrack,
            final Object soundTrack,
            final Object movieInfo,
            final OfflineWavLipSyncSampler.PreSampledAudio preSampled) {
        if (!hasLipSyncParameters(sites, lipSyncEnum, modelTrack)) {
            // Model has no LIPSYNC parameters configured: skip lip-sync baking without showing HintLipSyncSetting.
            return;
        }

        final Object lipSyncEffect = sites.trackLive2DModelLipSyncEffect().invoke(modelTrack);
        final Object lipSyncCompanion = sites.lipSyncEffectCompanion().readStatic();
        if (lipSyncEffect == null || lipSyncCompanion == null) {
            throw new IllegalStateException("LipSync effect or companion unavailable on model track");
        }
        final Object soundLevelAttrId = sites.lipSyncEffectAttrSoundLevel().invoke(lipSyncCompanion);
        if (soundLevelAttrId == null) {
            throw new IllegalStateException("LipSync ATTR_SOUND_LEVEL id is null");
        }
        final Object attr = sites.effectGetAttr().invoke(lipSyncEffect, soundLevelAttrId);
        if (attr == null || !sites.attrFClass().isInstance(attr)) {
            throw new IllegalStateException("LipSync sound level attribute is missing or not CMvAttrF");
        }
        final Object valueData = sites.attrFGetValueData().invoke(attr);
        if (valueData == null || !sites.mutableSequenceClass().isInstance(valueData)) {
            throw new IllegalStateException("LipSync sound level sequence is missing or not CMutableSequence");
        }

        final Object rawFps = sites.movieInfoFps().invoke(movieInfo);
        if (!(rawFps instanceof Number fpsNum)
                || !Double.isFinite(fpsNum.doubleValue())
                || fpsNum.doubleValue() <= 0.0) {
            throw new IllegalStateException("Invalid scene FPS for lip-sync baking: " + rawFps);
        }
        final double fps = fpsNum.doubleValue();

        final Object rawStart = sites.mediaTrackStart().invoke(soundTrack);
        final Object rawEnd = sites.trackEnd().invoke(soundTrack);
        final Object rawStartFrame = sites.mediaSoundTrackStartFrame().invoke(soundTrack);
        if (!(rawStart instanceof Number startNum)
                || !(rawEnd instanceof Number endNum)
                || !(rawStartFrame instanceof Number startFrameNum)) {
            throw new IllegalStateException("Sound track frame bounds are unavailable");
        }
        final int trackStart = startNum.intValue();
        final int trackEnd = endNum.intValue();
        final int soundStartFrame = startFrameNum.intValue();

        // The newly created CSceneSource has an empty CMutableSequence for ATTR_SOUND_LEVEL, so
        // per-frame mutableSequenceRemoveDoubleValueAuto calls are unnecessary. Write only even
        // frames (step 2) via unboxed primitive call sites to avoid boxing and varargs allocations.
        final VerifiedMethodCallSite setDoubleValueAuto = sites.mutableSequenceSetDoubleValueAuto();
        if (preSampled != null && preSampled.offlineSampled()) {
            for (int frame = trackStart; frame <= trackEnd; frame += 2) {
                final double level01 = preSampled.levelAt(frame, trackStart, soundStartFrame, fps);
                setDoubleValueAuto.invokeVoid(valueData, frame, Double.isFinite(level01) ? level01 : 0.0);
            }
        } else {
            final Object nullProgress = sites.nullProgressMonitorCreate().construct();
            if (nullProgress == null) {
                throw new IllegalStateException("Null progress monitor constructor returned null");
            }
            final Object soundLevel = sites.soundTrackGetSoundLevel().invoke(soundTrack, nullProgress);
            if (soundLevel == null) {
                throw new IllegalStateException("Failed to compute MovieSoundLevel for sound track");
            }
            final VerifiedMethodCallSite getLevel01 = sites.movieSoundLevelGetLevel01();
            for (int frame = trackStart; frame <= trackEnd; frame += 2) {
                final double sec = (frame - soundStartFrame) / fps;
                final double rawLevel = getLevel01.invokeDouble(soundLevel, sec);
                final double level01 = Double.isFinite(rawLevel) ? rawLevel : 0.0;
                setDoubleValueAuto.invokeVoid(valueData, frame, level01);
            }
        }

        final Object seqCompanion = sites.mutableSequenceCompanion().readStatic();
        if (seqCompanion != null) {
            sites.mutableSequenceOptimizeCurve().invoke(seqCompanion, valueData, null);
        }
    }

    private void addBuiltScenes(
            final GeneratedCreateSceneFromSoundsCallSites sites, final Object content, final List<Object> builtScenes) {
        final int lastIndex = builtScenes.size() - 1;
        for (int i = 0; i < builtScenes.size(); i++) {
            final boolean openScene = i == lastIndex;
            sites.animationContentAddScene().invoke(content, builtScenes.get(i), Boolean.valueOf(openScene));
        }
    }

    private void refreshAnimationScenesAndDirty(
            final GeneratedCreateSceneFromSoundsCallSites sites, final Object content) {
        final Object completePack = sites.animationContentCompletePack().invoke(content);
        if (completePack != null) {
            final Object updateManager = sites.completePackUpdateManager().invoke(completePack);
            if (updateManager != null) {
                sites.updateManagerUpdateScene().invoke(updateManager, content);
            }
        }
        sites.animationContentUpdateLastModified().invoke(content);
    }

    private void cancelOpenAnimationEdit(final GeneratedCreateSceneFromSoundsCallSites sites, final Object editMode) {
        try {
            if (Boolean.TRUE.equals(sites.sceneEditModeIsEditing().invoke(editMode))) {
                sites.sceneEditModeEndEdit().invoke(editMode, Boolean.TRUE, null);
            }
        } catch (RuntimeException ignored) {
            // Best-effort cleanup before reporting FAILED.
        }
    }

    private Set<Object> snapshotSceneDocs(final GeneratedCreateSceneFromSoundsCallSites sites, final Object content) {
        final Set<Object> snapshot = Collections.newSetFromMap(new IdentityHashMap<>());
        final Object rawDocs = sites.animationContentSceneDocs().invoke(content);
        if (rawDocs instanceof List<?> docs) {
            snapshot.addAll(docs);
        }
        return snapshot;
    }

    private List<Object> collectAddedSceneDocs(
            final GeneratedCreateSceneFromSoundsCallSites sites,
            final Object content,
            final Set<Object> existingSceneDocs) {
        final Object rawDocs = sites.animationContentSceneDocs().invoke(content);
        if (!(rawDocs instanceof List<?> currentDocs)) {
            return List.of();
        }
        final List<Object> addedDocs = new ArrayList<>();
        for (final Object doc : currentDocs) {
            if (doc != null && !existingSceneDocs.contains(doc)) {
                addedDocs.add(doc);
            }
        }
        return addedDocs;
    }

    private void rollbackAddedSceneDocs(
            final GeneratedCreateSceneFromSoundsCallSites sites,
            final Object content,
            final Set<Object> existingSceneDocs) {
        try {
            final List<Object> addedDocs = collectAddedSceneDocs(sites, content, existingSceneDocs);
            for (int i = addedDocs.size() - 1; i >= 0; i--) {
                sites.animationContentDeleteScene().invoke(content, addedDocs.get(i));
            }
        } catch (RuntimeException ignored) {
            // Best-effort rollback before reporting FAILED.
        }
    }

    private Set<Object> snapshotResourceEntries(
            final GeneratedCreateSceneFromSoundsCallSites sites, final Object resourceManager) {
        final Set<Object> snapshot = Collections.newSetFromMap(new IdentityHashMap<>());
        final Object rawEntries = sites.resourceManagerRefList().invoke(resourceManager);
        if (rawEntries instanceof List<?> entries) {
            snapshot.addAll(entries);
        }
        return snapshot;
    }

    private List<Object> collectAddedResourceEntries(
            final GeneratedCreateSceneFromSoundsCallSites sites,
            final Object resourceManager,
            final Set<Object> existingEntries) {
        final Object rawEntries = sites.resourceManagerRefList().invoke(resourceManager);
        if (!(rawEntries instanceof List<?> currentEntries)) {
            return List.of();
        }
        final List<Object> addedEntries = new ArrayList<>();
        for (final Object entry : currentEntries) {
            if (entry != null && !existingEntries.contains(entry)) {
                addedEntries.add(entry);
            }
        }
        return addedEntries;
    }

    private void rollbackAddedResourceEntries(
            final GeneratedCreateSceneFromSoundsCallSites sites,
            final Object resourceManager,
            final Object rootGroup,
            final Set<Object> existingEntries) {
        try {
            final List<Object> addedEntries = collectAddedResourceEntries(sites, resourceManager, existingEntries);
            for (int i = addedEntries.size() - 1; i >= 0; i--) {
                sites.resourceGroupRemove().invoke(rootGroup, addedEntries.get(i));
            }
        } catch (RuntimeException ignored) {
            // Best-effort rollback before reporting FAILED.
        }
    }

    private static String stripExtension(final String fileName) {
        if (fileName == null || fileName.isEmpty()) {
            return "Scene";
        }
        final int dot = fileName.lastIndexOf('.');
        if (dot <= 0) {
            return fileName;
        }
        return fileName.substring(0, dot);
    }
}
