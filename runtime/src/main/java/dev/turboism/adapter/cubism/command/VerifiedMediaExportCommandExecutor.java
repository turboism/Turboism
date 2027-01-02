package dev.turboism.adapter.cubism.command;

import static dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.*;

import dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.VideoAudioTrackSnapshot;
import dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.VideoRenderStaging;
import dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.VolumeEnvelopePoint;
import dev.turboism.adapter.cubism.command.batch.BatchMediaExportCoordinator;
import dev.turboism.adapter.cubism.command.batch.BatchSceneExportPlanner;
import dev.turboism.adapter.cubism.command.batch.MediaExportFfmpegSupport;
import dev.turboism.adapter.cubism.command.batch.StagedVideoScene;
import dev.turboism.adapter.cubism.command.export.AnimatedGifExportPipeline;
import dev.turboism.adapter.cubism.command.export.MediaFrameExportPipeline;
import dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor;
import dev.turboism.sdk.cubism.command.EditorAnimatedGifExportOptions;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorPngSequenceExportOptions;
import dev.turboism.sdk.cubism.command.EditorVideoExportOptions;
import dev.turboism.ui.host.EdtDispatch;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** Package-private executor for PNG sequence, animated GIF, video, and sound-scene commands. */
final class VerifiedMediaExportCommandExecutor {

    private final VerifiedEditorFileCommandOperations ops;
    private final VerifiedCreateSceneFromSoundsExecutor createSceneFromSoundsExecutor;

    VerifiedMediaExportCommandExecutor(final VerifiedEditorFileCommandOperations ops) {
        this.ops = ops;
        this.createSceneFromSoundsExecutor = new VerifiedCreateSceneFromSoundsExecutor(
                () -> ops.resolver,
                () -> ops.sceneContext.hasSceneAnimationAliases(),
                ops::hasAll,
                ops::activeSceneDocument,
                doc -> ops.sceneContext.animationContent(doc),
                () -> ops.sceneContext.activeAnimation(),
                ops::resolveLive2DModelTrack);
    }

    EditorCommandResult exportSceneAsPngSequence(final ResolvedEditorFileCommand command) {
        return exportSceneAsPngSequence(command, MediaFrameExportPipeline::createDefault);
    }

    EditorCommandResult exportSceneAsPngSequence(
            final ResolvedEditorFileCommand command, final MediaFrameExportPipeline.Factory pipelineFactory) {
        if (!command.bundleScoped()) return rejected(command);
        if (!ops.admit(command)) return rejected(command);
        final EditorPngSequenceExportOptions options = resolveOptions(
                command, EditorPngSequenceExportOptions.class, EditorPngSequenceExportOptions.defaults());
        if (options == null) return rejected(command);
        if (options.sceneScope().isMultiScene()) {
            return exportSceneAsPngSequenceBatch(command, options);
        }
        if (!hasAllRenderAliases(false)) return unavailable(command);
        final MediaExportContractCatalog.MediaExportProfile mediaProfile =
                mediaProfileFor(options.applyPhysicsAndMotionSync());
        if (mediaProfile == null) return unavailable(command);
        final Path target = command.file();
        final boolean isDir = Files.isDirectory(target);
        final Path outputDir = isDir ? target : (target.getParent() != null ? target.getParent() : Path.of("."));
        final String baseName = isDir
                ? "frame"
                : stripExtension(
                        target.getFileName() == null
                                ? "frame"
                                : target.getFileName().toString());
        final RenderSession session = EdtDispatch.call(
                "Cubism PNG sequence export setup",
                () -> prepareRenderSessionOnEdt(
                        command,
                        options.width(),
                        options.height(),
                        options.fps(),
                        options.startFrame(),
                        options.endFrame(),
                        options.transparentBackground(),
                        options.applyPhysicsAndMotionSync(),
                        false,
                        mediaProfile));
        if (session.immediateResult() != null) return session.immediateResult();
        final SceneExportBounds bounds = session.bounds();
        final int outputFrameCount =
                computeOutputFrameCount(bounds.sceneTotalFrames(), bounds.sceneFps(), bounds.outputFps());
        final MediaFrameExportPipeline pipeline =
                pipelineFactory.create(bounds.width(), bounds.height(), outputFrameCount);
        final boolean useFastDefault = options.quality() == MediaFrameExportPipeline.DEFAULT_PNG_QUALITY;
        boolean succeeded = false;
        try {
            final String format = "%s_%0" + options.zeroPadDigits() + "d.png";
            final Path firstFrame = pipeline.runSequence(
                    outputFrameCount,
                    idx -> mapOutputFrameToSceneFrame(
                            idx, bounds.startFrame(), bounds.endFrame(), bounds.sceneFps(), bounds.outputFps()),
                    idx -> outputDir.resolve(String.format(Locale.ROOT, format, baseName, bounds.startFrame() + idx)),
                    (sceneFrame, frameFile) -> EdtDispatch.call(
                            "Cubism PNG sequence render frame",
                            () -> renderAndCaptureFrameOnEdt(
                                    session.renderCtx(),
                                    session.frameTime(),
                                    sceneFrame,
                                    session.imageUnpremultiply(),
                                    frameFile)),
                    options.quality(),
                    useFastDefault);
            MediaFrameExportPipeline.copyAnchorFrameQuietly(firstFrame, target);
            succeeded = true;
            return executed(command);
        } catch (IOException | RuntimeException failure) {
            pipeline.markAborted(failure);
            return failed(command);
        } finally {
            if (!succeeded) pipeline.abortAndAwaitQuiescence();
            disposeRenderContextOnEdt("Cubism PNG sequence render context dispose", session.renderCtx());
        }
    }

    private EditorCommandResult exportSceneAsPngSequenceBatch(
            final ResolvedEditorFileCommand command, final EditorPngSequenceExportOptions options) {
        if (!VerifiedMotionCommandExecutor.hasBatchSceneExportAliases(ops) || !hasAllMediaRenderAliases(false)) {
            return unavailable(command);
        }
        final MediaExportContractCatalog.MediaExportProfile mediaProfile =
                mediaProfileFor(options.applyPhysicsAndMotionSync());
        if (mediaProfile == null) return unavailable(command);
        return EdtDispatch.call("Cubism PNG sequence batch export", () -> {
            final BatchSceneExportPlanner.PlanOutcome plan =
                    VerifiedMotionCommandExecutor.planBatchSceneExport(ops, command, options.sceneScope(), null);
            if (!plan.ok()) return VerifiedMotionCommandExecutor.mapPlanFailure(command, plan.status());
            final Object imageUnpremultiply = readImageUnpremultiply();
            if (imageUnpremultiply == null) return unavailable(command);
            final BatchSceneExportPlanner.OutcomeStatus status = BatchMediaExportCoordinator.exportPngSequenceBatch(
                    plan,
                    options,
                    (root, file) -> EditorFileUsePointGuard.admitBundleWrite(root, file, command.overwritePolicy())
                            .allowed(),
                    videoBatchCallbacks(command, mediaProfile, imageUnpremultiply));
            return VerifiedMotionCommandExecutor.mapPlanFailure(command, status);
        });
    }

    EditorCommandResult exportSceneAsAnimatedGif(final ResolvedEditorFileCommand command) {
        return exportSceneAsAnimatedGif(command, AnimatedGifExportPipeline::createDefault);
    }

    EditorCommandResult exportSceneAsAnimatedGif(
            final ResolvedEditorFileCommand command, final AnimatedGifExportPipeline.Factory pipelineFactory) {
        if (!ops.admit(command)) return rejected(command);
        final EditorAnimatedGifExportOptions options = resolveOptions(
                command, EditorAnimatedGifExportOptions.class, EditorAnimatedGifExportOptions.defaults());
        if (options == null) return rejected(command);
        if (options.sceneScope().isMultiScene()) {
            return exportSceneAsAnimatedGifBatch(command, options, pipelineFactory);
        }
        if (!hasAllRenderAliases(false)) {
            return unavailable(command);
        }
        final MediaExportContractCatalog.MediaExportProfile mediaProfile =
                mediaProfileFor(options.applyPhysicsAndMotionSync());
        if (mediaProfile == null) return unavailable(command);
        final Path outputPath = command.file().toAbsolutePath().normalize();
        final Path outputFileName = outputPath.getFileName();
        if (outputFileName == null || !outputFileName.toString().endsWith(".gif") || Files.isDirectory(outputPath)) {
            return failed(command);
        }
        final Path parentDir = outputPath.getParent();
        if (parentDir == null || !Files.isDirectory(parentDir) || !Files.isWritable(parentDir)) {
            return failed(command);
        }
        if (Thread.currentThread().isInterrupted()) return failed(command);
        final RenderSession session = EdtDispatch.call(
                "Cubism animated GIF export setup",
                () -> prepareRenderSessionOnEdt(
                        command,
                        options.width(),
                        options.height(),
                        options.fps(),
                        options.startFrame(),
                        options.endFrame(),
                        options.transparentBackground(),
                        options.applyPhysicsAndMotionSync(),
                        false,
                        options.supersampling(),
                        mediaProfile));
        if (session.immediateResult() != null) return session.immediateResult();
        return runAnimatedGifPipeline(session, outputPath, options, pipelineFactory)
                ? executed(command)
                : failed(command);
    }

    private EditorCommandResult exportSceneAsAnimatedGifBatch(
            final ResolvedEditorFileCommand command,
            final EditorAnimatedGifExportOptions options,
            final AnimatedGifExportPipeline.Factory pipelineFactory) {
        if (!command.bundleScoped()) return rejected(command);
        if (!VerifiedMotionCommandExecutor.hasBatchSceneExportAliases(ops) || !hasAllMediaRenderAliases(false)) {
            return unavailable(command);
        }
        final MediaExportContractCatalog.MediaExportProfile mediaProfile =
                mediaProfileFor(options.applyPhysicsAndMotionSync());
        if (mediaProfile == null) return unavailable(command);
        if (Thread.currentThread().isInterrupted()) return failed(command);
        final BatchSceneExportPlanner.PlanOutcome plan = BatchSceneExportPlanner.resolveTargets(
                command.bundleScoped(),
                command.file(),
                options.sceneScope(),
                ".gif",
                () -> EdtDispatch.call("Cubism animated GIF batch enumerate scenes", () -> {
                    final Object activeDoc = ops.activeSceneDocument();
                    if (activeDoc == null) return List.of();
                    return BatchSceneExportPlanner.enumerateScenes(
                            ops.motions.batchExportCallSites(ops.resolver),
                            ops.sceneContext.animationContent(activeDoc));
                }),
                (root, path) -> EditorFileUsePointGuard.admitBundleWrite(root, path, command.overwritePolicy())
                        .allowed());
        if (!plan.ok()) return VerifiedMotionCommandExecutor.mapPlanFailure(command, plan.status());
        final BatchSceneExportPlanner.OutcomeStatus status = BatchMediaExportCoordinator.exportAnimatedGifBatch(
                plan,
                options,
                (root, path) -> EditorFileUsePointGuard.admitBundleWrite(root, path, command.overwritePolicy())
                        .allowed(),
                gifBatchCallbacks(command, mediaProfile, pipelineFactory));
        return VerifiedMotionCommandExecutor.mapPlanFailure(command, status);
    }

    private boolean runAnimatedGifPipeline(
            final RenderSession session,
            final Path outputPath,
            final EditorAnimatedGifExportOptions options,
            final AnimatedGifExportPipeline.Factory pipelineFactory) {
        final SceneExportBounds bounds = session.bounds();
        final int outputFrameCount =
                computeOutputFrameCount(bounds.sceneTotalFrames(), bounds.sceneFps(), bounds.outputFps());
        final int renderWidth = options.supersampling() ? Math.multiplyExact(bounds.width(), 2) : bounds.width();
        final int renderHeight = options.supersampling() ? Math.multiplyExact(bounds.height(), 2) : bounds.height();
        final AnimatedGifExportPipeline pipeline = pipelineFactory.create(renderWidth, renderHeight, outputFrameCount);
        boolean succeeded = false;
        try {
            pipeline.runSequence(
                    outputPath,
                    bounds.width(),
                    bounds.height(),
                    bounds.outputFps(),
                    outputFrameCount,
                    options,
                    idx -> mapOutputFrameToSceneFrame(
                            idx, bounds.startFrame(), bounds.endFrame(), bounds.sceneFps(), bounds.outputFps()),
                    sceneFrame -> EdtDispatch.call(
                            "Cubism animated GIF render frame",
                            () -> renderAndCaptureFrameOnEdt(
                                    session.renderCtx(),
                                    session.frameTime(),
                                    sceneFrame,
                                    session.imageUnpremultiply(),
                                    null)));
            succeeded = true;
            return true;
        } catch (IOException | RuntimeException failure) {
            pipeline.markAborted(failure);
            return false;
        } finally {
            if (!succeeded) {
                pipeline.abortAndAwaitQuiescence();
            }
            disposeRenderContextOnEdt("Cubism animated GIF render context dispose", session.renderCtx());
        }
    }

    private static final long VIDEO_ENCODE_TIMEOUT_SECONDS = 300L;
    private static final double MIN_AUDIO_VOLUME_DB = -96.0;
    private static final double MAX_AUDIO_VOLUME_DB = 24.0;
    private static final double VOLUME_CONSTANT_EPSILON_DB = 1e-4;
    static final int FILTER_COMPLEX_SCRIPT_THRESHOLD = MediaExportFfmpegSupport.FILTER_COMPLEX_SCRIPT_THRESHOLD;

    /** Immutable snapshot of an active unmuted sound track captured on the Cubism UI thread. */
    EditorCommandResult exportSceneAsVideo(final ResolvedEditorFileCommand command) {
        final VideoRenderStaging staging = renderVideoFramesOnEdt(command);
        if (staging.immediateResult() != null) {
            return staging.immediateResult();
        }
        return encodeRenderedVideoOffEdt(command, staging);
    }

    /**
     * Stages temporary PNG frames and collects active audio snapshots for video export.
     *
     * <p>Brackets only host setup, audio collection, per-frame rendering/unpremultiplication/pixel
     * snapshot extraction, and render-context disposal on the Cubism Swing EDT; PNG encoding and
     * duplicate frame copying execute off the EDT in a bounded parallel
     * {@link MediaFrameExportPipeline} before returning the staging directory for {@code ffmpeg}.</p>
     */
    VideoRenderStaging renderVideoFramesOnEdt(final ResolvedEditorFileCommand command) {
        return renderVideoFramesOnEdt(command, MediaFrameExportPipeline::createDefault);
    }

    VideoRenderStaging renderVideoFramesOnEdt(
            final ResolvedEditorFileCommand command, final MediaFrameExportPipeline.Factory pipelineFactory) {
        if (!ops.admit(command)) return VideoRenderStaging.immediate(rejected(command));
        final EditorVideoExportOptions options =
                resolveOptions(command, EditorVideoExportOptions.class, EditorVideoExportOptions.defaults());
        if (options == null) return VideoRenderStaging.immediate(rejected(command));
        if (options.sceneScope().isMultiScene()) {
            return renderVideoFramesBatchOnEdt(command, options);
        }
        if (!hasAllRenderAliases(true)) {
            return VideoRenderStaging.immediate(unavailable(command));
        }
        final MediaExportContractCatalog.MediaExportProfile mediaProfile =
                mediaProfileFor(options.applyPhysicsAndMotionSync());
        if (mediaProfile == null || (options.includeAudio() && !hasAllAudioExportAliases())) {
            return VideoRenderStaging.immediate(unavailable(command));
        }
        final RenderSession session = EdtDispatch.call(
                "Cubism video export setup",
                () -> prepareRenderSessionOnEdt(
                        command,
                        options.width(),
                        options.height(),
                        options.fps(),
                        options.startFrame(),
                        options.endFrame(),
                        options.transparentBackground(),
                        options.applyPhysicsAndMotionSync(),
                        options.includeAudio(),
                        mediaProfile));
        if (session.immediateResult() != null) return VideoRenderStaging.immediate(session.immediateResult());
        final SceneExportBounds bounds = session.bounds();
        final int outputFrameCount =
                computeOutputFrameCount(bounds.sceneTotalFrames(), bounds.sceneFps(), bounds.outputFps());
        Path tempDir = null;
        MediaFrameExportPipeline pipeline = null;
        boolean staged = false;
        try {
            tempDir = Files.createTempDirectory("turboism-video-export-");
            final Path stagingDir = tempDir;
            pipeline = pipelineFactory.create(bounds.width(), bounds.height(), outputFrameCount);
            pipeline.runSequence(
                    outputFrameCount,
                    idx -> mapOutputFrameToSceneFrame(
                            idx, bounds.startFrame(), bounds.endFrame(), bounds.sceneFps(), bounds.outputFps()),
                    idx -> stagingDir.resolve(String.format(Locale.ROOT, "frame_%06d.png", idx)),
                    (sceneFrame, frameFile) -> EdtDispatch.call(
                            "Cubism video render frame",
                            () -> renderAndCaptureFrameOnEdt(
                                    session.renderCtx(),
                                    session.frameTime(),
                                    sceneFrame,
                                    session.imageUnpremultiply(),
                                    frameFile)),
                    MediaFrameExportPipeline.DEFAULT_PNG_QUALITY,
                    true);
            staged = true;
            return new VideoRenderStaging(
                    null,
                    tempDir,
                    bounds.sceneFps(),
                    bounds.outputFps(),
                    bounds.startFrame(),
                    bounds.sceneTotalFrames(),
                    options,
                    session.audioTracks(),
                    List.of());
        } catch (IOException | RuntimeException failure) {
            if (pipeline != null) {
                pipeline.markAborted(failure);
            }
            return VideoRenderStaging.immediate(failed(command));
        } finally {
            if (!staged && pipeline != null) {
                pipeline.abortAndAwaitQuiescence();
            }
            try {
                disposeRenderContextOnEdt("Cubism video render context dispose", session.renderCtx());
            } finally {
                if (!staged && tempDir != null) {
                    MediaExportFfmpegSupport.deleteDirectoryQuietly(tempDir);
                }
            }
        }
    }

    private RenderSession prepareRenderSessionOnEdt(
            final ResolvedEditorFileCommand command,
            final int requestedWidth,
            final int requestedHeight,
            final double requestedFps,
            final int requestedStartFrame,
            final int requestedEndFrame,
            final boolean transparentBackground,
            final boolean applyPhysicsAndMotionSync,
            final boolean includeAudio,
            final MediaExportContractCatalog.MediaExportProfile mediaProfile) {
        return prepareRenderSessionOnEdt(
                command,
                requestedWidth,
                requestedHeight,
                requestedFps,
                requestedStartFrame,
                requestedEndFrame,
                transparentBackground,
                applyPhysicsAndMotionSync,
                includeAudio,
                false,
                mediaProfile);
    }

    private RenderSession prepareRenderSessionOnEdt(
            final ResolvedEditorFileCommand command,
            final int requestedWidth,
            final int requestedHeight,
            final double requestedFps,
            final int requestedStartFrame,
            final int requestedEndFrame,
            final boolean transparentBackground,
            final boolean applyPhysicsAndMotionSync,
            final boolean includeAudio,
            final boolean supersampling,
            final MediaExportContractCatalog.MediaExportProfile mediaProfile) {
        final Object sceneDoc = ops.activeSceneDocument();
        if (sceneDoc == null) return RenderSession.immediate(invalidState(command));
        final SceneExportBounds bounds = resolveSceneExportBounds(
                sceneDoc, requestedWidth, requestedHeight, requestedFps, requestedStartFrame, requestedEndFrame);
        if (bounds == null) return RenderSession.immediate(invalidState(command));
        final Object imageUnpremultiply = readImageUnpremultiply();
        if (imageUnpremultiply == null) return RenderSession.immediate(unavailable(command));
        final List<VideoAudioTrackSnapshot> audioTracks;
        if (includeAudio) {
            try {
                audioTracks = collectActiveAudioTracksOnEdt(sceneDoc, bounds);
            } catch (RuntimeException failure) {
                return RenderSession.immediate(failed(command));
            }
            if (audioTracks == null) return RenderSession.immediate(failed(command));
        } else {
            audioTracks = List.of();
        }
        final int renderWidth;
        final int renderHeight;
        try {
            renderWidth = supersampling ? Math.multiplyExact(bounds.width(), 2) : bounds.width();
            renderHeight = supersampling ? Math.multiplyExact(bounds.height(), 2) : bounds.height();
        } catch (ArithmeticException overflow) {
            return RenderSession.immediate(invalidState(command));
        }
        final Object renderCtx = createRenderContext(
                sceneDoc,
                renderWidth,
                renderHeight,
                transparentBackground,
                applyPhysicsAndMotionSync,
                mediaProfile.renderContext());
        if (renderCtx == null) return RenderSession.immediate(failed(command));
        try {
            final Object frameTime =
                    ops.callSites(ops.resolver).newFileMediaFrameTimeCreate().construct(bounds.startFrame());
            return new RenderSession(null, bounds, imageUnpremultiply, audioTracks, renderCtx, frameTime);
        } catch (RuntimeException failure) {
            ops.callSites(ops.resolver).fileMediaRenderCtxDispose().invoke(renderCtx);
            return RenderSession.immediate(failed(command));
        }
    }

    private RenderSession prepareSceneRenderSessionOnEdt(
            final ResolvedEditorFileCommand command,
            final Object sceneDoc,
            final SceneExportBounds bounds,
            final boolean transparentBackground,
            final boolean applyPhysicsAndMotionSync,
            final boolean supersampling,
            final MediaExportContractCatalog.MediaExportProfile mediaProfile) {
        final Object imageUnpremultiply = readImageUnpremultiply();
        if (imageUnpremultiply == null) return RenderSession.immediate(unavailable(command));
        final int renderWidth;
        final int renderHeight;
        try {
            renderWidth = supersampling ? Math.multiplyExact(bounds.width(), 2) : bounds.width();
            renderHeight = supersampling ? Math.multiplyExact(bounds.height(), 2) : bounds.height();
        } catch (ArithmeticException overflow) {
            return RenderSession.immediate(invalidState(command));
        }
        final Object renderCtx = createRenderContext(
                sceneDoc,
                renderWidth,
                renderHeight,
                transparentBackground,
                applyPhysicsAndMotionSync,
                mediaProfile.renderContext());
        if (renderCtx == null) return RenderSession.immediate(failed(command));
        try {
            final Object frameTime =
                    ops.callSites(ops.resolver).newFileMediaFrameTimeCreate().construct(bounds.startFrame());
            return new RenderSession(null, bounds, imageUnpremultiply, List.of(), renderCtx, frameTime);
        } catch (RuntimeException failure) {
            ops.callSites(ops.resolver).fileMediaRenderCtxDispose().invoke(renderCtx);
            return RenderSession.immediate(failed(command));
        }
    }

    private boolean hasAllRenderAliases(final boolean requireFps) {
        return ops.sceneContext.hasSceneDocumentAliases() && hasAllMediaRenderAliases(requireFps);
    }

    private boolean hasAllMediaRenderAliases(final boolean requireFps) {
        return (!requireFps || ops.hasAll(MOVIE_INFO_FPS))
                && ops.hasAll(
                        SCENE_MOVIE_INFO,
                        MOVIE_INFO_DURATION,
                        MEDIA_SCENE_WIDTH,
                        MEDIA_SCENE_HEIGHT,
                        MEDIA_FRAME_TIME_CREATE,
                        MEDIA_FRAME_TIME_SET,
                        MEDIA_RENDER_CTX_CREATE,
                        MEDIA_RENDER_CTX_DISPOSE,
                        MEDIA_RENDER_CTX_RENDER_FRAME,
                        MEDIA_WRITABLE_IMAGE_BUFFERED_IMAGE,
                        MEDIA_IMAGE_UNPREMULTIPLY_INSTANCE,
                        MEDIA_IMAGE_UNPREMULTIPLY_APPLY,
                        MEDIA_WRITABLE_IMAGE_WRITE_IMAGE);
    }

    private MediaExportContractCatalog.MediaExportProfile mediaProfile() {
        return MediaExportContractCatalog.instance()
                .forVersion(ops.resolver.admittedCubismVersion())
                .orElse(null);
    }

    private MediaExportContractCatalog.MediaExportProfile mediaProfileFor(final boolean applyPhysicsAndMotionSync) {
        final MediaExportContractCatalog.MediaExportProfile profile = mediaProfile();
        return profile != null
                        && (!applyPhysicsAndMotionSync
                                || profile.renderContext().hasPhysicsMotionSyncArg())
                ? profile
                : null;
    }

    private static <T> T resolveOptions(
            final ResolvedEditorFileCommand command, final Class<T> type, final T defaults) {
        if (command.options().isEmpty()) return defaults;
        final Object raw = command.options().get();
        return type.isInstance(raw) ? type.cast(raw) : null;
    }

    private Object readImageUnpremultiply() {
        return ops.callSites(ops.resolver)
                .fileMediaImageUnpremultiplyInstanceStaticField()
                .readStatic();
    }

    private VideoRenderStaging renderVideoFramesBatchOnEdt(
            final ResolvedEditorFileCommand command, final EditorVideoExportOptions options) {
        if (!command.bundleScoped()) return VideoRenderStaging.immediate(rejected(command));
        if (!VerifiedMotionCommandExecutor.hasBatchSceneExportAliases(ops) || !hasAllMediaRenderAliases(true)) {
            return VideoRenderStaging.immediate(unavailable(command));
        }
        final MediaExportContractCatalog.MediaExportProfile mediaProfile =
                mediaProfileFor(options.applyPhysicsAndMotionSync());
        if (mediaProfile == null || (options.includeAudio() && !hasAllAudioExportAliases())) {
            return VideoRenderStaging.immediate(unavailable(command));
        }
        final String containerExt = "." + options.format().name().toLowerCase(Locale.ROOT);
        return EdtDispatch.call("Cubism video batch export staging", () -> {
            final BatchSceneExportPlanner.PlanOutcome plan = VerifiedMotionCommandExecutor.planBatchSceneExport(
                    ops, command, options.sceneScope(), containerExt);
            if (!plan.ok()) {
                return VideoRenderStaging.immediate(
                        VerifiedMotionCommandExecutor.mapPlanFailure(command, plan.status()));
            }
            final Object imageUnpremultiply = readImageUnpremultiply();
            if (imageUnpremultiply == null) return VideoRenderStaging.immediate(unavailable(command));
            final BatchMediaExportCoordinator.VideoStageOutcome<VideoAudioTrackSnapshot> outcome =
                    BatchMediaExportCoordinator.stageVideoBatchOnEdt(
                            plan, options, videoBatchCallbacks(command, mediaProfile, imageUnpremultiply));
            if (outcome.status() != BatchSceneExportPlanner.OutcomeStatus.OK) {
                return VideoRenderStaging.immediate(
                        VerifiedMotionCommandExecutor.mapPlanFailure(command, outcome.status()));
            }
            return new VideoRenderStaging(null, null, 0.0, 0.0, 0, 0, options, List.of(), outcome.stagedScenes());
        });
    }

    private boolean hasAllAudioExportAliases() {
        return ops.hasAll(
                SCENE_ANIMATION,
                ANIMATION_CURRENT_SCENE,
                SCENE_ALL_SOUND_TRACKS,
                MEDIA_SOUND_TRACK,
                MEDIA_SOUND_TRACK_ENTRY_TRACK,
                MEDIA_SOUND_TRACK_ENTRY_PARENT_SCENE_TRACK,
                MEDIA_SOUND_TRACK_ENTRY_EFFECTIVE_START_FRAME,
                MEDIA_SOUND_TRACK_DEFAULT_VOLUME,
                MEDIA_SOUND_TRACK_START_FRAME,
                MEDIA_TRACK_IS_SOUND_TRACK,
                MEDIA_TRACK_MUTE,
                MEDIA_TRACK_VISIBLE_IN_HIERARCHY,
                MEDIA_TRACK_SOLO_OR_VISIBLE,
                MEDIA_TRACK_START,
                MEDIA_TRACK_INTERNAL_OFFSET,
                MEDIA_TRACK_DURATION,
                MEDIA_TRACK_IS_REPEAT,
                MEDIA_TRACK_SOUND_EFFECT,
                MEDIA_LINKED_TRACK_RESOURCE_REF,
                MEDIA_RESOURCE_REF_SRC_FILE,
                MEDIA_SOUND_EFFECT_ATTR_VOLUME,
                MEDIA_ATTR_VOLUME_DOUBLE_VALUE,
                MEDIA_ATTR_VOLUME_KEY_FRAMES);
    }

    /**
     * Collects active, unmuted, hierarchy-visible top-level and nested sound tracks overlapping
     * {@code [bounds.startFrame(), bounds.endFrame()]}.
     * Returns {@code null} to fail closed when an active overlapping sound track references a missing or unreadable file.
     */
    private List<VideoAudioTrackSnapshot> collectActiveAudioTracksOnEdt(
            final Object sceneDoc, final SceneExportBounds bounds) {
        final Object animation = ops.sceneContext.animation(sceneDoc);
        if (animation == null) return List.of();
        final Object scene =
                ops.callSites(ops.resolver).fileAnimationCurrentScene().invoke(animation);
        return collectActiveAudioTracksForSceneOnEdt(scene, bounds);
    }

    private List<VideoAudioTrackSnapshot> collectActiveAudioTracksForSceneOnEdt(
            final Object scene, final SceneExportBounds bounds) {
        if (scene == null) return List.of();
        final Object rawEntries =
                ops.callSites(ops.resolver).fileSceneAllSoundTracks().invoke(scene);
        if (!(rawEntries instanceof List<?> entries) || entries.isEmpty()) {
            return List.of();
        }
        final List<VideoAudioTrackSnapshot> snapshots = new ArrayList<>();
        for (Object entry : entries) {
            if (entry == null) continue;
            final Object track =
                    ops.callSites(ops.resolver).fileMediaSoundTrackEntryTrack().invoke(entry);
            if (track == null
                    || !ops.callSites(ops.resolver).fileMediaSoundTrackClass().isInstance(track)) continue;
            if (!Boolean.TRUE.equals(
                    ops.callSites(ops.resolver).fileMediaTrackIsSoundTrack().invoke(track))) continue;
            if (!isTrackAudible(track)) continue;

            final Object parentSceneTrack = ops.callSites(ops.resolver)
                    .fileMediaSoundTrackEntryParentSceneTrack()
                    .invoke(entry);
            if (parentSceneTrack != null && !isTrackAudible(parentSceneTrack)) continue;

            final int durationFrames =
                    asInt(ops.callSites(ops.resolver).fileMediaTrackDuration().invoke(track), 0);
            if (durationFrames <= 0) continue;

            final int trackStartFrame = asInt(
                    ops.callSites(ops.resolver)
                            .fileMediaSoundTrackEntryEffectiveStartFrame()
                            .invoke(entry),
                    0);
            final int rawLocalStart =
                    asInt(ops.callSites(ops.resolver).fileMediaTrackStart().invoke(track), 0);
            final int trackLocalStart = rawLocalStart != 0
                    ? rawLocalStart
                    : asInt(
                            ops.callSites(ops.resolver)
                                    .fileMediaSoundTrackStartFrame()
                                    .invoke(track),
                            0);
            final int nestedFrameShift = trackStartFrame - trackLocalStart;
            final int internalOffsetFrames = Math.max(
                    0,
                    asInt(
                            ops.callSites(ops.resolver)
                                    .fileMediaTrackInternalOffset()
                                    .invoke(track),
                            0));
            final boolean repeat = Boolean.TRUE.equals(
                    ops.callSites(ops.resolver).fileMediaTrackIsRepeat().invoke(track));

            if (trackStartFrame > bounds.endFrame()) continue;
            if (!repeat && (long) trackStartFrame + durationFrames <= bounds.startFrame()) continue;

            final Object resourceRef = ops.callSites(ops.resolver)
                    .fileMediaLinkedTrackResourceRef()
                    .invoke(track);
            final Object rawFile = resourceRef == null
                    ? null
                    : ops.callSites(ops.resolver).fileMediaResourceRefSrcFile().invoke(resourceRef);
            if (!(rawFile instanceof File srcFile)) {
                return null;
            }
            final Path normalizedFile = srcFile.toPath().toAbsolutePath().normalize();
            if (!Files.isRegularFile(normalizedFile) || !Files.isReadable(normalizedFile)) {
                return null;
            }

            final int activeStartFrame = Math.max(bounds.startFrame(), trackStartFrame);
            final int activeEndFrame = repeat
                    ? bounds.endFrame()
                    : (int) Math.min(bounds.endFrame(), (long) trackStartFrame + durationFrames - 1L);
            final TrackVolumeResolution volume =
                    resolveTrackVolume(track, activeStartFrame, activeEndFrame, nestedFrameShift, bounds.sceneFps());
            snapshots.add(new VideoAudioTrackSnapshot(
                    normalizedFile,
                    trackStartFrame,
                    internalOffsetFrames,
                    durationFrames,
                    repeat,
                    volume.constantDb(),
                    volume.envelope()));
        }
        return List.copyOf(snapshots);
    }

    private record TrackVolumeResolution(double constantDb, List<VolumeEnvelopePoint> envelope) {}

    private TrackVolumeResolution resolveTrackVolume(
            final Object track,
            final int activeStartFrame,
            final int activeEndFrame,
            final int nestedFrameShift,
            final double sceneFps) {
        double defaultVolumeDb = 0.0;
        final Object rawDefault =
                ops.callSites(ops.resolver).fileMediaSoundTrackDefaultVolume().invoke(track);
        if (rawDefault instanceof Number num && Double.isFinite(num.doubleValue())) {
            defaultVolumeDb = num.doubleValue();
        }
        final Object soundEffect =
                ops.callSites(ops.resolver).fileMediaTrackSoundEffect().invoke(track);
        if (soundEffect != null) {
            try {
                final Object attrVolume = ops.callSites(ops.resolver)
                        .fileMediaSoundEffectAttrVolume()
                        .invoke(soundEffect);
                if (attrVolume != null) {
                    final Object rawKeyFrames = ops.callSites(ops.resolver)
                            .fileMediaAttrVolumeKeyFrames()
                            .invoke(attrVolume);
                    if (rawKeyFrames instanceof int[] keyFrames
                            && keyFrames.length > 1
                            && activeEndFrame > activeStartFrame) {
                        final int sampleCount = activeEndFrame - activeStartFrame + 1;
                        final double[] samples = new double[sampleCount];
                        double minDb = Double.POSITIVE_INFINITY;
                        double maxDb = Double.NEGATIVE_INFINITY;
                        for (int offset = 0; offset < sampleCount; offset++) {
                            final int evalFrame = (activeStartFrame + offset) - nestedFrameShift;
                            final double value = evaluateAttrVolumeDb(defaultVolumeDb, attrVolume, evalFrame);
                            samples[offset] = value;
                            if (value < minDb) minDb = value;
                            if (value > maxDb) maxDb = value;
                        }
                        if (maxDb - minDb > VOLUME_CONSTANT_EPSILON_DB) {
                            return new TrackVolumeResolution(samples[0], compressCollinearEnvelope(samples, sceneFps));
                        }
                        return new TrackVolumeResolution(samples[0], List.of());
                    }
                    final double constantDb =
                            evaluateAttrVolumeDb(defaultVolumeDb, attrVolume, activeStartFrame - nestedFrameShift);
                    return new TrackVolumeResolution(constantDb, List.of());
                }
            } catch (RuntimeException ignored) {
                // Fall back to default volume when the sound effect volume attribute is uninitialized.
            }
        }
        return new TrackVolumeResolution(clampVolumeDb(defaultVolumeDb), List.of());
    }

    private double evaluateAttrVolumeDb(final double defaultVolumeDb, final Object attrVolume, final int evalFrame) {
        double volumeDb = defaultVolumeDb;
        final Object rawAttrValue =
                ops.callSites(ops.resolver).fileMediaAttrVolumeDoubleValue().invoke(attrVolume, evalFrame);
        if (rawAttrValue instanceof Number num && Double.isFinite(num.doubleValue())) {
            volumeDb += num.doubleValue();
        }
        return clampVolumeDb(volumeDb);
    }

    private static double clampVolumeDb(final double volumeDb) {
        return Math.max(MIN_AUDIO_VOLUME_DB, Math.min(MAX_AUDIO_VOLUME_DB, volumeDb));
    }

    static List<VolumeEnvelopePoint> compressCollinearEnvelope(final double[] samples, final double sceneFps) {
        return MediaExportFfmpegSupport.compressCollinearEnvelope(samples, sceneFps).stream()
                .map(p -> new VolumeEnvelopePoint(p.timeSec(), p.volumeDb()))
                .toList();
    }

    private static int asInt(final Object raw, final int fallback) {
        return raw instanceof Number num ? num.intValue() : fallback;
    }

    /** Encodes staged PNG frames and audio snapshots through ffmpeg off the UI thread with a bounded timeout. */
    EditorCommandResult encodeRenderedVideoOffEdt(
            final ResolvedEditorFileCommand command, final VideoRenderStaging staging) {
        if (!staging.batchScenes().isEmpty()) {
            return BatchMediaExportCoordinator.encodeVideoBatchOffEdt(
                    staging.batchScenes(),
                    staging.options(),
                    executed(command),
                    videoBatchCallbacks(command, null, null));
        }
        final Path tempDir = staging.tempDir();
        try {
            return encodeSingleVideoOffEdt(
                    command,
                    tempDir,
                    command.file(),
                    staging.outputFps(),
                    staging.sceneFps(),
                    staging.startFrame(),
                    staging.sceneTotalFrames(),
                    staging.options(),
                    staging.audioTracks());
        } finally {
            if (tempDir != null) {
                MediaExportFfmpegSupport.deleteDirectoryQuietly(tempDir);
            }
        }
    }

    private BatchMediaExportCoordinator.GifBatchCallbacks gifBatchCallbacks(
            final ResolvedEditorFileCommand command,
            final MediaExportContractCatalog.MediaExportProfile mediaProfile,
            final AnimatedGifExportPipeline.Factory pipelineFactory) {
        return new BatchMediaExportCoordinator.GifBatchCallbacks() {
            @Override
            public BatchMediaExportCoordinator.SceneBounds resolveBounds(
                    Object doc, int w, int h, double fps, int s, int e) {
                return EdtDispatch.call(
                        "Cubism animated GIF batch resolve bounds",
                        () -> toCoordinatorBounds(resolveSceneExportBounds(doc, w, h, fps, s, e)));
            }

            @Override
            public boolean exportSingleGif(
                    Object doc,
                    BatchMediaExportCoordinator.SceneBounds b,
                    Path out,
                    EditorAnimatedGifExportOptions opts) {
                final SceneExportBounds sceneBounds = new SceneExportBounds(
                        b.width(), b.height(), b.sceneFps(), b.outputFps(), b.startFrame(), b.endFrame());
                final RenderSession session = EdtDispatch.call(
                        "Cubism animated GIF batch export setup",
                        () -> prepareSceneRenderSessionOnEdt(
                                command,
                                doc,
                                sceneBounds,
                                opts.transparentBackground(),
                                opts.applyPhysicsAndMotionSync(),
                                opts.supersampling(),
                                mediaProfile));
                if (session.immediateResult() != null) {
                    return false;
                }
                return runAnimatedGifPipeline(session, out, opts, pipelineFactory);
            }
        };
    }

    private BatchMediaExportCoordinator.VideoBatchCallbacks<VideoAudioTrackSnapshot> videoBatchCallbacks(
            final ResolvedEditorFileCommand command,
            final MediaExportContractCatalog.MediaExportProfile mediaProfile,
            final Object imageUnpremultiply) {
        return new BatchMediaExportCoordinator.VideoBatchCallbacks<>() {
            @Override
            public BatchMediaExportCoordinator.SceneBounds resolveBounds(
                    Object doc, int w, int h, double fps, int s, int e) {
                return toCoordinatorBounds(resolveSceneExportBounds(doc, w, h, fps, s, e));
            }

            @Override
            public Object createRenderContext(
                    Object doc, int w, int h, boolean transparent, boolean applyPhysicsAndMotionSync) {
                return VerifiedMediaExportCommandExecutor.this.createRenderContext(
                        doc, w, h, transparent, applyPhysicsAndMotionSync, mediaProfile.renderContext());
            }

            @Override
            public void disposeRenderContext(Object ctx) {
                ops.callSites(ops.resolver).fileMediaRenderCtxDispose().invoke(ctx);
            }

            @Override
            public Object createFrameTime(int startFrame) {
                return ops.callSites(ops.resolver).newFileMediaFrameTimeCreate().construct(startFrame);
            }

            @Override
            public void setFrameTime(Object ft, int frame) {
                ops.callSites(ops.resolver).fileMediaFrameTimeSet().invoke(ft, frame);
            }

            @Override
            public void renderAndWritePng(Object ctx, Object ft, Path file, int q) throws IOException {
                renderAndWriteFrame(ctx, ft, imageUnpremultiply, file, q);
            }

            @Override
            public List<VideoAudioTrackSnapshot> collectAudioTracks(
                    Object src, BatchMediaExportCoordinator.SceneBounds b) {
                return collectActiveAudioTracksForSceneOnEdt(
                        src,
                        new SceneExportBounds(
                                b.width(), b.height(), b.sceneFps(), b.outputFps(), b.startFrame(), b.endFrame()));
            }

            @Override
            public void renderAndWriteVideoFrame(Object ctx, Object ft, Path file) throws IOException {
                renderAndWriteFrame(ctx, ft, imageUnpremultiply, file, -1);
            }

            @Override
            public void deleteDirectoryQuietly(Path dir) {
                MediaExportFfmpegSupport.deleteDirectoryQuietly(dir);
            }

            @Override
            public EditorCommandResult encodeSingleScene(
                    StagedVideoScene<VideoAudioTrackSnapshot> sc, EditorVideoExportOptions opts) {
                return encodeSingleVideoOffEdt(
                        command,
                        sc.tempDir(),
                        sc.outputFile(),
                        sc.outputFps(),
                        sc.sceneFps(),
                        sc.startFrame(),
                        sc.sceneTotalFrames(),
                        opts,
                        sc.audioTracks());
            }
        };
    }

    private static BatchMediaExportCoordinator.SceneBounds toCoordinatorBounds(final SceneExportBounds b) {
        return b == null
                ? null
                : new BatchMediaExportCoordinator.SceneBounds(
                        b.width(),
                        b.height(),
                        b.sceneFps(),
                        b.outputFps(),
                        b.startFrame(),
                        b.endFrame(),
                        b.sceneTotalFrames());
    }

    private boolean isTrackAudible(final Object track) {
        if (Boolean.TRUE.equals(ops.callSites(ops.resolver).fileMediaTrackMute().invoke(track))) return false;
        return Boolean.TRUE.equals(ops.callSites(ops.resolver)
                        .fileMediaTrackVisibleInHierarchy()
                        .invoke(track))
                && Boolean.TRUE.equals(ops.callSites(ops.resolver)
                        .fileMediaTrackSoloOrVisible()
                        .invoke(track));
    }

    private EditorCommandResult encodeSingleVideoOffEdt(
            final ResolvedEditorFileCommand command,
            final Path tempDir,
            final Path outputFile,
            final double outputFps,
            final double sceneFps,
            final int startFrame,
            final int sceneTotalFrames,
            final EditorVideoExportOptions options,
            final List<VideoAudioTrackSnapshot> audioTracks) {
        final List<String> ffmpegCmd = buildVideoEncodeCommand(
                tempDir, outputFile, outputFps, sceneFps, startFrame, sceneTotalFrames, options, audioTracks);
        return switch (MediaExportFfmpegSupport.runFfmpegEncode(ffmpegCmd, VIDEO_ENCODE_TIMEOUT_SECONDS)) {
            case EXECUTED -> executed(command);
            case UNAVAILABLE -> unavailable(command);
            case FAILED -> failed(command);
        };
    }

    EditorCommandResult createSceneFromSounds(final List<File> soundFiles, final Optional<String> targetModelName) {
        return createSceneFromSoundsExecutor.execute(soundFiles, targetModelName);
    }

    private Object createRenderContext(
            final Object sceneDoc,
            final int width,
            final int height,
            final boolean transparent,
            final boolean applyPhysicsAndMotionSync,
            final MediaExportContractCatalog.RenderContextContract renderContextContract) {
        final Object[] args = renderContextContract.buildArguments(
                sceneDoc, width, height, transparent, applyPhysicsAndMotionSync, false);
        return ops.callSites(ops.resolver).newFileMediaRenderCtxCreate().construct(args);
    }

    private MediaFrameExportPipeline.FrameSnapshot renderAndCaptureFrameOnEdt(
            final Object renderCtx,
            final Object frameTime,
            final int sceneFrame,
            final Object imageUnpremultiply,
            final Path fallbackFrameFile) {
        ops.callSites(ops.resolver).fileMediaFrameTimeSet().invoke(frameTime, sceneFrame);
        final RenderedFrame rendered = renderAndUnpremultiply(renderCtx, frameTime, imageUnpremultiply);
        if (rendered.bufferedImage() instanceof BufferedImage image) {
            return MediaFrameExportPipeline.captureSnapshot(image);
        }
        if (fallbackFrameFile == null) {
            throw new IllegalStateException("Rendered frame BufferedImage is unavailable for pixel snapshot");
        }
        ops.callSites(ops.resolver)
                .fileMediaWritableImageWriteImage()
                .invoke(rendered.writableImage(), fallbackFrameFile.toFile());
        return null;
    }

    private void renderAndWriteFrame(
            final Object renderCtx,
            final Object frameTime,
            final Object imageUnpremultiply,
            final Path frameFile,
            final int quality) {
        final RenderedFrame rendered = renderAndUnpremultiply(renderCtx, frameTime, imageUnpremultiply);
        if (quality > 0 && rendered.bufferedImage() instanceof BufferedImage image) {
            writePngWithQuality(image, frameFile, quality);
        } else {
            ops.callSites(ops.resolver)
                    .fileMediaWritableImageWriteImage()
                    .invoke(rendered.writableImage(), frameFile.toFile());
        }
    }

    private RenderedFrame renderAndUnpremultiply(
            final Object renderCtx, final Object frameTime, final Object imageUnpremultiply) {
        final Object writableImage =
                ops.callSites(ops.resolver).fileMediaRenderCtxRenderFrame().invoke(renderCtx, frameTime);
        if (writableImage == null) throw new IllegalStateException("Rendered frame image is null");
        final Object bufferedImage = ops.callSites(ops.resolver)
                .fileMediaWritableImageBufferedImage()
                .invoke(writableImage);
        if (bufferedImage == null) throw new IllegalStateException("Rendered frame BufferedImage is null");
        ops.callSites(ops.resolver).fileMediaImageUnpremultiplyApply().invoke(imageUnpremultiply, bufferedImage);
        return new RenderedFrame(writableImage, bufferedImage);
    }

    private record RenderedFrame(Object writableImage, Object bufferedImage) {}

    private void disposeRenderContextOnEdt(final String label, final Object renderCtx) {
        if (renderCtx == null) return;
        EdtDispatch.call(label, () -> {
            ops.callSites(ops.resolver).fileMediaRenderCtxDispose().invoke(renderCtx);
            return null;
        });
    }

    static void writePngWithQuality(final BufferedImage image, final Path frameFile, final int quality) {
        MediaExportFfmpegSupport.writePngWithQuality(image, frameFile, quality);
    }

    static int computeOutputFrameCount(final int sceneTotalFrames, final double sceneFps, final double outputFps) {
        return MediaExportFfmpegSupport.computeOutputFrameCount(sceneTotalFrames, sceneFps, outputFps);
    }

    static int mapOutputFrameToSceneFrame(
            final int outputIndex,
            final int startFrame,
            final int endFrame,
            final double sceneFps,
            final double outputFps) {
        return MediaExportFfmpegSupport.mapOutputFrameToSceneFrame(
                outputIndex, startFrame, endFrame, sceneFps, outputFps);
    }

    SceneExportBounds resolveSceneExportBounds(
            final Object sceneDoc,
            final int requestedWidth,
            final int requestedHeight,
            final double requestedFps,
            final int requestedStartFrame,
            final int requestedEndFrame) {
        final Object rawW = ops.callSites(ops.resolver).fileMediaSceneWidth().invoke(sceneDoc);
        final Object rawH = ops.callSites(ops.resolver).fileMediaSceneHeight().invoke(sceneDoc);
        final Object movieInfo =
                ops.callSites(ops.resolver).fileSceneMovieInfo().invoke(sceneDoc);
        if (!(rawW instanceof Number wNum) || !(rawH instanceof Number hNum) || movieInfo == null) {
            return null;
        }
        final int width = requestedWidth > 0 ? requestedWidth : wNum.intValue();
        final int height = requestedHeight > 0 ? requestedHeight : hNum.intValue();
        if (width <= 0 || height <= 0) {
            return null;
        }
        final Object rawDuration =
                ops.callSites(ops.resolver).fileMovieInfoDuration().invoke(movieInfo);
        final int duration = rawDuration instanceof Number dNum ? Math.max(1, dNum.intValue()) : 1;
        final double sceneFps = ops.resolver.hasAlias(MOVIE_INFO_FPS)
                        && ops.callSites(ops.resolver).fileMovieInfoFps().invoke(movieInfo) instanceof Number fNum
                        && fNum.doubleValue() > 0.0
                ? fNum.doubleValue()
                : 30.0;
        final double outputFps = requestedFps > 0.0 ? requestedFps : sceneFps;
        final int startFrame = Math.max(0, requestedStartFrame);
        final int endFrame = requestedEndFrame > 0 ? requestedEndFrame : Math.max(startFrame, duration - 1);
        if (startFrame > endFrame) {
            return null;
        }
        return new SceneExportBounds(width, height, sceneFps, outputFps, startFrame, endFrame);
    }

    static List<String> buildVideoEncodeCommand(
            final Path tempDir,
            final Path outputFile,
            final double fps,
            final int startFrame,
            final int totalFrames,
            final EditorVideoExportOptions options,
            final List<VideoAudioTrackSnapshot> audioTracks) {
        return buildVideoEncodeCommand(tempDir, outputFile, fps, fps, startFrame, totalFrames, options, audioTracks);
    }

    static List<String> buildVideoEncodeCommand(
            final Path tempDir,
            final Path outputFile,
            final double outputFps,
            final double sceneFps,
            final int startFrame,
            final int sceneTotalFrames,
            final EditorVideoExportOptions options,
            final List<VideoAudioTrackSnapshot> audioTracks) {
        return MediaExportFfmpegSupport.buildVideoEncodeCommand(
                tempDir,
                outputFile,
                outputFps,
                sceneFps,
                startFrame,
                sceneTotalFrames,
                options,
                toAudioSpecs(audioTracks));
    }

    static String buildAudioFilterComplex(
            final List<VideoAudioTrackSnapshot> audioTracks,
            final double fps,
            final int exportStartFrame,
            final int totalFrames) {
        return buildAudioFilterComplex(audioTracks, fps, exportStartFrame, totalFrames, Math.max(1, totalFrames) / fps);
    }

    static String buildAudioFilterComplex(
            final List<VideoAudioTrackSnapshot> audioTracks,
            final double fps,
            final int exportStartFrame,
            final int totalFrames,
            final double outputDurationSec) {
        return MediaExportFfmpegSupport.buildAudioFilterComplex(
                toAudioSpecs(audioTracks), fps, exportStartFrame, totalFrames, outputDurationSec);
    }

    static String buildPiecewiseVolumeExpression(final List<VolumeEnvelopePoint> points) {
        return MediaExportFfmpegSupport.buildPiecewiseVolumeExpression(points.stream()
                .map(p -> new MediaExportFfmpegSupport.VolumePoint(p.timeSec(), p.volumeDb()))
                .toList());
    }

    private static List<MediaExportFfmpegSupport.AudioTrackSpec> toAudioSpecs(
            final List<VideoAudioTrackSnapshot> audioTracks) {
        if (audioTracks == null || audioTracks.isEmpty()) return List.of();
        return audioTracks.stream()
                .map(t -> new MediaExportFfmpegSupport.AudioTrackSpec(
                        t.sourceFile(),
                        t.startFrame(),
                        t.internalOffsetFrames(),
                        t.durationFrames(),
                        t.repeat(),
                        t.volumeDb(),
                        t.volumeEnvelope().stream()
                                .map(p -> new MediaExportFfmpegSupport.VolumePoint(p.timeSec(), p.volumeDb()))
                                .toList()))
                .toList();
    }

    private static String stripExtension(final String fileName) {
        final int dot = fileName.lastIndexOf('.');
        return dot > 0 ? fileName.substring(0, dot) : fileName;
    }

    private record RenderSession(
            EditorCommandResult immediateResult,
            SceneExportBounds bounds,
            Object imageUnpremultiply,
            List<VideoAudioTrackSnapshot> audioTracks,
            Object renderCtx,
            Object frameTime) {
        static RenderSession immediate(final EditorCommandResult result) {
            return new RenderSession(result, null, null, List.of(), null, null);
        }
    }

    record SceneExportBounds(int width, int height, double sceneFps, double outputFps, int startFrame, int endFrame) {
        int sceneTotalFrames() {
            return endFrame - startFrame + 1;
        }
    }
}
