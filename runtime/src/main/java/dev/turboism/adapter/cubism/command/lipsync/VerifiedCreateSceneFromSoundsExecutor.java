package dev.turboism.adapter.cubism.command.lipsync;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorModelTrackTarget;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.ui.host.EdtDispatch;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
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
import java.util.concurrent.atomic.AtomicBoolean;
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
            String targetId,
            Optional<String> audioSourceId,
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
    private volatile BakeLifecycleHook bakeLifecycleHook = BakeLifecycleHook.NO_OP;
    private static final ThreadLocal<BakeLifecycleHook> SCOPED_BAKE_HOOK = new ThreadLocal<>();

    /**
     * Runs {@code action} with {@code hook} bound as the active bake lifecycle hook on the current thread.
     *
     * @param <T> result type returned by {@code action}
     * @param hook bake lifecycle hook to bind for the duration of {@code action} (falls back to {@link BakeLifecycleHook#NO_OP} when {@code null})
     * @param action action to execute while {@code hook} is bound
     * @return result returned by {@code action}
     */
    public static <T> T withBakeLifecycleHook(final BakeLifecycleHook hook, final Supplier<T> action) {
        final BakeLifecycleHook previous = SCOPED_BAKE_HOOK.get();
        SCOPED_BAKE_HOOK.set(hook == null ? BakeLifecycleHook.NO_OP : hook);
        try {
            return action.get();
        } finally {
            if (previous == null) {
                SCOPED_BAKE_HOOK.remove();
            } else {
                SCOPED_BAKE_HOOK.set(previous);
            }
        }
    }

    /** Lifecycle hook for {@code CREATE_SCENE_FROM_SOUNDS} bake events. */
    public interface BakeLifecycleHook {
        /** No-op hook used when no session lifecycle publisher is bound. */
        BakeLifecycleHook NO_OP = new BakeLifecycleHook() {
            @Override
            public Optional<String> checkBeforeVetoAndPublishBefore(
                    final String targetId, final Optional<String> audioSourceId) {
                return Optional.empty();
            }

            @Override
            public void publishOn(
                    final String targetId,
                    final Optional<String> audioSourceId,
                    final int bakedParameterCount,
                    final int totalKeyframesWritten,
                    final int createdSceneCount) {}

            @Override
            public void publishAfter(
                    final String targetId,
                    final Optional<String> audioSourceId,
                    final int bakedParameterCount,
                    final int totalKeyframesWritten,
                    final int createdSceneCount,
                    final boolean succeeded) {}
        };

        /**
         * Runs the synchronous {@code BeforeVeto} check and, when allowed, publishes the {@code Before} phase.
         *
         * @param targetId logical bake target identifier
         * @param audioSourceId optional audio source identifier for the bake
         * @return non-empty veto reason when cancelled, or {@link Optional#empty()} when allowed
         */
        Optional<String> checkBeforeVetoAndPublishBefore(String targetId, Optional<String> audioSourceId);

        /**
         * Publishes the {@code On} phase after the bake commits successfully.
         *
         * @param targetId logical bake target identifier
         * @param audioSourceId optional audio source identifier for the bake
         * @param bakedParameterCount number of parameters baked
         * @param totalKeyframesWritten total keyframes written
         * @param createdSceneCount number of scenes created
         */
        void publishOn(
                String targetId,
                Optional<String> audioSourceId,
                int bakedParameterCount,
                int totalKeyframesWritten,
                int createdSceneCount);

        /**
         * Publishes the terminal {@code After} phase once the bake finishes or fails.
         *
         * @param targetId logical bake target identifier
         * @param audioSourceId optional audio source identifier for the bake
         * @param bakedParameterCount number of parameters baked
         * @param totalKeyframesWritten total keyframes written
         * @param createdSceneCount number of scenes created
         * @param succeeded whether the bake committed successfully
         */
        void publishAfter(
                String targetId,
                Optional<String> audioSourceId,
                int bakedParameterCount,
                int totalKeyframesWritten,
                int createdSceneCount,
                boolean succeeded);
    }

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
        return execute(soundFiles, targetModelName, resolveActiveHook());
    }

    /**
     * Creates one scene per audio file using the three-stage off-EDT pipeline and the supplied
     * {@link BakeLifecycleHook}.
     *
     * @param soundFiles ordered non-empty list of audio files to turn into scenes
     * @param targetModelName optional model track name to copy and bind into each created scene
     * @param hook lifecycle hook invoked for {@code BeforeVeto}/{@code Before}/{@code On}/{@code After} phases
     * @return command execution result describing success, rejection, unavailability, invalid state, or failure
     */
    public EditorCommandResult execute(
            final List<File> soundFiles, final Optional<String> targetModelName, final BakeLifecycleHook hook) {
        return execute(
                soundFiles,
                targetModelName,
                hook,
                WorkerLaneHolder.INSTANCE,
                OfflineWavLipSyncSampler::decodeAndPreSample);
    }

    EditorCommandResult execute(
            final List<File> soundFiles,
            final Optional<String> targetModelName,
            final Executor workerExecutor,
            final AudioPreSampler preSampler) {
        return execute(soundFiles, targetModelName, resolveActiveHook(), workerExecutor, preSampler);
    }

    private EditorCommandResult execute(
            final List<File> soundFiles,
            final Optional<String> targetModelName,
            final BakeLifecycleHook hook,
            final Executor workerExecutor,
            final AudioPreSampler preSampler) {
        final BakeLifecycleHook activeHook = hook == null ? BakeLifecycleHook.NO_OP : hook;
        final String commandId = EditorParameterizedCommand.CREATE_SCENE_FROM_SOUNDS.id();
        if (SwingUtilities.isEventDispatchThread()) {
            final Stage1Outcome stage1 = captureSnapshotOnEdt(soundFiles, targetModelName);
            if (stage1.immediateResult() != null) {
                return stage1.immediateResult();
            }
            final CreateSceneSnapshot snapshot = stage1.snapshot();
            final Optional<String> vetoReason =
                    activeHook.checkBeforeVetoAndPublishBefore(snapshot.targetId(), snapshot.audioSourceId());
            if (vetoReason.isPresent()) {
                return new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId);
            }
            final AtomicBoolean afterPublished = new AtomicBoolean(false);
            final List<OfflineWavLipSyncSampler.PreSampledAudio> preSampled;
            try {
                preSampled = CompletableFuture.supplyAsync(
                                () -> preSampleAudioBatchOffEdt(snapshot, preSampler), workerExecutor)
                        .get();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                publishAfterOnce(afterPublished, activeHook, snapshot, 0, 0, 0, false);
                return new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId);
            } catch (ExecutionException | RuntimeException failure) {
                publishAfterOnce(afterPublished, activeHook, snapshot, 0, 0, 0, false);
                return new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId);
            }
            return commitPreSampledOnEdt(snapshot, preSampled, activeHook, afterPublished);
        }
        final CompletableFuture<EditorCommandResult> future =
                executeAsync(soundFiles, targetModelName, activeHook, workerExecutor, preSampler);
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
        return executeAsync(soundFiles, targetModelName, resolveActiveHook(), workerExecutor, preSampler);
    }

    private CompletableFuture<EditorCommandResult> executeAsync(
            final List<File> soundFiles,
            final Optional<String> targetModelName,
            final BakeLifecycleHook hook,
            final Executor workerExecutor,
            final AudioPreSampler preSampler) {
        Objects.requireNonNull(workerExecutor, "workerExecutor");
        Objects.requireNonNull(preSampler, "preSampler");
        final BakeLifecycleHook activeHook = hook == null ? BakeLifecycleHook.NO_OP : hook;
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
        final Optional<String> vetoReason =
                activeHook.checkBeforeVetoAndPublishBefore(snapshot.targetId(), snapshot.audioSourceId());
        if (vetoReason.isPresent()) {
            return CompletableFuture.completedFuture(
                    new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId));
        }
        final AtomicBoolean afterPublished = new AtomicBoolean(false);
        final CompletableFuture<List<OfflineWavLipSyncSampler.PreSampledAudio>> sampleFuture;
        try {
            sampleFuture = CompletableFuture.supplyAsync(
                    () -> preSampleAudioBatchOffEdt(snapshot, preSampler), workerExecutor);
        } catch (RuntimeException rejected) {
            publishAfterOnce(afterPublished, activeHook, snapshot, 0, 0, 0, false);
            return CompletableFuture.completedFuture(
                    new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId));
        }
        final CompletableFuture<EditorCommandResult> resultFuture = new CompletableFuture<>();
        sampleFuture.whenComplete((preSampled, failure) -> {
            if (failure != null) {
                publishAfterOnce(afterPublished, activeHook, snapshot, 0, 0, 0, false);
                resultFuture.complete(new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId));
                return;
            }
            EdtDispatch.postDeferred(STAGE3_EDT_LABEL, () -> {
                if (resultFuture.isCancelled()) {
                    publishAfterOnce(afterPublished, activeHook, snapshot, 0, 0, 0, false);
                    return;
                }
                try {
                    resultFuture.complete(commitPreSampledOnEdt(snapshot, preSampled, activeHook, afterPublished));
                } catch (final Throwable commitFailure) {
                    FatalErrors.rethrowIfFatal(commitFailure);
                    publishAfterOnce(afterPublished, activeHook, snapshot, 0, 0, 0, false);
                    resultFuture.complete(new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId));
                }
            });
        });
        resultFuture.whenComplete((ignored, failure) -> {
            if (resultFuture.isCancelled()) {
                sampleFuture.cancel(false);
                publishAfterOnce(afterPublished, activeHook, snapshot, 0, 0, 0, false);
            }
        });
        return resultFuture;
    }

    private BakeLifecycleHook resolveActiveHook() {
        final BakeLifecycleHook scoped = SCOPED_BAKE_HOOK.get();
        return scoped != null ? scoped : bakeLifecycleHook;
    }

    private static void publishAfterOnce(
            final AtomicBoolean afterPublished,
            final BakeLifecycleHook hook,
            final CreateSceneSnapshot snapshot,
            final int bakedParams,
            final int totalKeyframes,
            final int createdScenes,
            final boolean succeeded) {
        if (afterPublished.compareAndSet(false, true)) {
            hook.publishAfter(
                    snapshot.targetId(),
                    snapshot.audioSourceId(),
                    bakedParams,
                    totalKeyframes,
                    createdScenes,
                    succeeded);
        }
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
        final double sceneFps =
                CreateSceneFromSoundsSceneBuilder.snapshotSceneFps(sites, animation, DEFAULT_SCENE_FPS);
        final boolean lipSyncConfigured =
                CreateSceneFromSoundsSceneBuilder.hasLipSyncParameters(sites, lipSyncEnum, sourceModelTrack);
        final String targetId = targetModelName.filter(s -> !s.isBlank()).orElse(modelSrcFile.getName());
        final Optional<String> audioSourceId =
                soundFiles.size() == 1 ? Optional.of(soundFiles.get(0).getPath()) : Optional.empty();
        return Stage1Outcome.ready(new CreateSceneSnapshot(
                commandId,
                sites,
                List.copyOf(soundFiles),
                targetId,
                audioSourceId,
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
            final CreateSceneSnapshot snapshot,
            final List<OfflineWavLipSyncSampler.PreSampledAudio> preSampled,
            final BakeLifecycleHook bakeHook,
            final AtomicBoolean afterPublished) {
        final String commandId = snapshot.commandId();
        if (!isSnapshotContextStillValid(snapshot)) {
            publishAfterOnce(afterPublished, bakeHook, snapshot, 0, 0, 0, false);
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final GeneratedCreateSceneFromSoundsCallSites sites = snapshot.sites();
        final Object content = snapshot.content();
        final Object animation = snapshot.animation();
        final Object editMode = snapshot.editMode();
        final Object resourceManager = snapshot.resourceManager();
        final Object rootGroup = snapshot.rootGroup();
        final List<File> soundFiles = snapshot.soundFiles();

        final Set<Object> existingSceneDocs = CreateSceneFromSoundsSceneBuilder.snapshotSceneDocs(sites, content);
        final Set<Object> existingResourceEntries =
                CreateSceneFromSoundsSceneBuilder.snapshotResourceEntries(sites, resourceManager);
        boolean editBegun = false;
        boolean succeeded = false;
        int bakedParamsMetric = 0;
        int totalKeyframesMetric = 0;
        int createdScenesMetric = 0;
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
            int totalBakedKeyframes = 0;
            int bakedSceneCount = 0;
            for (int i = 0; i < resolvedSoundResources.size(); i++) {
                final File soundFile = soundFiles.get(i);
                final Object soundResource = resolvedSoundResources.get(i);
                final CreateSceneFromSoundsSceneBuilder.BuiltSceneResult built =
                        CreateSceneFromSoundsSceneBuilder.buildSceneForSound(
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
                builtScenes.add(built.sceneSource());
                if (built.keyframesWritten() > 0) {
                    bakedSceneCount++;
                    totalBakedKeyframes += built.keyframesWritten();
                }
            }

            final List<Object> immutableNewSoundResources = List.copyOf(newlyCreatedSoundResources);
            final List<Object> immutableBuiltScenes = List.copyOf(builtScenes);
            CreateSceneFromSoundsSceneBuilder.addBuiltScenes(sites, content, immutableBuiltScenes);

            final List<Object> trackedAddedDocs = new ArrayList<>(
                    CreateSceneFromSoundsSceneBuilder.collectAddedSceneDocs(sites, content, existingSceneDocs));
            final List<Object> trackedAddedResourceEntries =
                    new ArrayList<>(CreateSceneFromSoundsSceneBuilder.collectAddedResourceEntries(
                            sites, resourceManager, existingResourceEntries));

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
                final Set<Object> beforeRedoResources =
                        CreateSceneFromSoundsSceneBuilder.snapshotResourceEntries(sites, resourceManager);
                for (final Object soundResource : immutableNewSoundResources) {
                    sites.resourceGroupAdd().invoke(rootGroup, soundResource, -1);
                }
                trackedAddedResourceEntries.clear();
                trackedAddedResourceEntries.addAll(CreateSceneFromSoundsSceneBuilder.collectAddedResourceEntries(
                        sites, resourceManager, beforeRedoResources));

                final Set<Object> beforeRedoDocs =
                        CreateSceneFromSoundsSceneBuilder.snapshotSceneDocs(sites, content);
                CreateSceneFromSoundsSceneBuilder.addBuiltScenes(sites, content, immutableBuiltScenes);
                trackedAddedDocs.clear();
                trackedAddedDocs.addAll(
                        CreateSceneFromSoundsSceneBuilder.collectAddedSceneDocs(sites, content, beforeRedoDocs));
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
                CreateSceneFromSoundsSceneBuilder.refreshAnimationScenesAndDirty(sites, content);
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
            CreateSceneFromSoundsSceneBuilder.refreshAnimationScenesAndDirty(sites, content);
            bakedParamsMetric = bakedSceneCount;
            totalKeyframesMetric = totalBakedKeyframes;
            createdScenesMetric = immutableBuiltScenes.size();
            succeeded = true;
            bakeHook.publishOn(
                    snapshot.targetId(),
                    snapshot.audioSourceId(),
                    bakedParamsMetric,
                    totalKeyframesMetric,
                    createdScenesMetric);
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, commandId);
        } catch (RuntimeException failure) {
            CreateSceneFromSoundsSceneBuilder.rollbackAddedSceneDocs(sites, content, existingSceneDocs);
            CreateSceneFromSoundsSceneBuilder.rollbackAddedResourceEntries(
                    sites, resourceManager, rootGroup, existingResourceEntries);
            if (editBegun) {
                CreateSceneFromSoundsSceneBuilder.cancelOpenAnimationEdit(sites, editMode);
            }
            return new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId);
        } finally {
            publishAfterOnce(
                    afterPublished,
                    bakeHook,
                    snapshot,
                    bakedParamsMetric,
                    totalKeyframesMetric,
                    createdScenesMetric,
                    succeeded);
        }
    }

    /**
     * Binds the session-owned bake lifecycle hook.
     *
     * @param hook bake lifecycle hook
     */
    public void bindBakeLifecycleHook(final BakeLifecycleHook hook) {
        this.bakeLifecycleHook = Objects.requireNonNull(hook, "hook");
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
}
