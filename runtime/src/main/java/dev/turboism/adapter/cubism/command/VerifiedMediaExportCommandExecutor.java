package dev.turboism.adapter.cubism.command;

import static dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.*;

import dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.VideoAudioTrackSnapshot;
import dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.VideoRenderStaging;
import dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.VolumeEnvelopePoint;
import dev.turboism.adapter.cubism.command.batch.BatchMediaExportCoordinator;
import dev.turboism.adapter.cubism.command.batch.BatchSceneExportPlanner;
import dev.turboism.adapter.cubism.command.batch.MediaExportFfmpegSupport;
import dev.turboism.adapter.cubism.command.batch.StagedVideoScene;
import dev.turboism.adapter.cubism.command.export.MediaFrameExportPipeline;
import dev.turboism.adapter.cubism.command.lipsync.VerifiedCreateSceneFromSoundsExecutor;
import dev.turboism.sdk.cubism.command.EditorAnimatedGifExportOptions;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorPngSequenceExportOptions;
import dev.turboism.sdk.cubism.command.EditorVideoExportOptions;
import dev.turboism.sdk.cubism.command.export.EditorSceneExportScope;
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
import java.util.concurrent.CancellationException;
import java.util.concurrent.Executor;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;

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
        if (options.sceneScope().isMultiScene())
            return exportSceneAsPngSequenceBatch(command, options, pipelineFactory);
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
        final boolean useFastDefault = options.quality() == MediaFrameExportPipeline.DEFAULT_PNG_QUALITY;
        try {
            final String format = "%s_%0" + options.zeroPadDigits() + "d.png";
            final Path firstFrame = runPipelineSequence(
                    pipelineFactory,
                    "Cubism PNG sequence render frame",
                    session.handle(),
                    session.imageUnpremultiply(),
                    bounds.toCoordinator(),
                    outputFrameCount,
                    idx -> outputDir.resolve(String.format(Locale.ROOT, format, baseName, bounds.startFrame() + idx)),
                    options.quality(),
                    useFastDefault,
                    () -> false);
            MediaFrameExportPipeline.copyAnchorFrameQuietly(firstFrame, target);
            return executed(command);
        } catch (IOException | RuntimeException failure) {
            return failed(command);
        } finally {
            disposeRenderContextOnEdt(
                    "Cubism PNG sequence render context dispose",
                    session.handle().renderCtx());
        }
    }

    private EditorCommandResult exportSceneAsPngSequenceBatch(
            final ResolvedEditorFileCommand command,
            final EditorPngSequenceExportOptions options,
            final MediaFrameExportPipeline.Factory pipelineFactory) {
        final BatchSetup<BatchMediaExportCoordinator.PreparedPngScene> setup = prepareBatchSetup(
                command,
                options.sceneScope(),
                null,
                false,
                options.applyPhysicsAndMotionSync(),
                false,
                "Cubism PNG sequence batch setup",
                (plan, mediaProfile, imageUnpremultiply) -> {
                    final BatchMediaExportCoordinator.PngBatchPreparation prep =
                            BatchMediaExportCoordinator.preparePngSequenceBatchOnEdt(
                                    plan,
                                    options,
                                    (root, file) -> EditorFileUsePointGuard.admitBundleWrite(
                                                    root, file, command.overwritePolicy())
                                            .allowed(),
                                    this::resolveCoordinatorBounds);
                    return prep.status() != BatchSceneExportPlanner.OutcomeStatus.OK
                            ? BatchSetup.immediate(VerifiedMotionCommandExecutor.mapPlanFailure(command, prep.status()))
                            : new BatchSetup<>(null, mediaProfile, imageUnpremultiply, prep.scenes());
                });
        if (setup.immediateResult() != null) return setup.immediateResult();
        return VerifiedMotionCommandExecutor.mapPlanFailure(
                command,
                BatchMediaExportCoordinator.exportPngSequenceBatch(
                        setup.scenes(),
                        options,
                        videoBatchCallbacks(
                                command, setup.mediaProfile(), setup.imageUnpremultiply(), pipelineFactory, null)));
    }

    EditorCommandResult exportSceneAsAnimatedGif(final ResolvedEditorFileCommand command) {
        if (!ops.admit(command)) return rejected(command);
        final EditorAnimatedGifExportOptions options = resolveOptions(
                command, EditorAnimatedGifExportOptions.class, EditorAnimatedGifExportOptions.defaults());
        if (options == null) return rejected(command);
        if (options.sceneScope().isMultiScene()) return exportSceneAsAnimatedGifBatch(command, options);
        if (!ops.sceneContext.hasSceneDocumentAliases() || !hasAllGifExportAliases()) return unavailable(command);
        final MediaExportContractCatalog.MediaExportProfile mediaProfile = mediaProfile();
        if (mediaProfile == null) return unavailable(command);
        final MediaExportContractCatalog.GifExportContract gifContract = mediaProfile.gifExport();
        if (options.applyPhysicsAndMotionSync() && !gifContract.hasPhysicsMotionSyncArg()) {
            return unavailable(command);
        }
        final Object sceneDoc = ops.activeSceneDocument();
        if (sceneDoc == null) return invalidState(command);
        final SceneExportBounds bounds = resolveSceneExportBounds(
                sceneDoc, options.width(), options.height(), options.fps(), options.startFrame(), options.endFrame());
        if (bounds == null) return invalidState(command);
        final Path outputPath = command.file().toAbsolutePath().normalize();
        final Path outputFileName = outputPath.getFileName();
        if (outputFileName == null || !outputFileName.toString().endsWith(".gif") || Files.isDirectory(outputPath)) {
            return failed(command);
        }
        final Path parentDir = outputPath.getParent();
        if (parentDir == null || !Files.isDirectory(parentDir) || !Files.isWritable(parentDir)) return failed(command);
        final Object appCtrlImpl = ops.callSites(ops.resolver)
                .fileMediaAppCtrlInstanceStaticField()
                .readStatic();
        if (appCtrlImpl == null) return unavailable(command);
        try {
            return invokeGifExport(appCtrlImpl, gifContract, sceneDoc, bounds.toCoordinator(), outputPath, options)
                    ? executed(command)
                    : failed(command);
        } catch (RuntimeException failure) {
            return failed(command);
        }
    }

    private EditorCommandResult exportSceneAsAnimatedGifBatch(
            final ResolvedEditorFileCommand command, final EditorAnimatedGifExportOptions options) {
        if (!command.bundleScoped()) return rejected(command);
        if (!VerifiedMotionCommandExecutor.hasBatchSceneExportAliases(ops) || !hasAllGifExportAliases()) {
            return unavailable(command);
        }
        final MediaExportContractCatalog.MediaExportProfile mediaProfile = mediaProfile();
        if (mediaProfile == null) return unavailable(command);
        final MediaExportContractCatalog.GifExportContract gifContract = mediaProfile.gifExport();
        if (options.applyPhysicsAndMotionSync() && !gifContract.hasPhysicsMotionSyncArg()) {
            return unavailable(command);
        }
        final Object appCtrlImpl = ops.callSites(ops.resolver)
                .fileMediaAppCtrlInstanceStaticField()
                .readStatic();
        if (appCtrlImpl == null) return unavailable(command);
        final BatchSceneExportPlanner.PlanOutcome plan =
                VerifiedMotionCommandExecutor.planBatchSceneExport(ops, command, options.sceneScope(), ".gif");
        if (!plan.ok()) return VerifiedMotionCommandExecutor.mapPlanFailure(command, plan.status());
        final BatchSceneExportPlanner.OutcomeStatus status = BatchMediaExportCoordinator.exportAnimatedGifBatch(
                plan,
                options,
                (root, path) -> EditorFileUsePointGuard.admitBundleWrite(root, path, command.overwritePolicy())
                        .allowed(),
                gifBatchCallbacks(appCtrlImpl, gifContract));
        return VerifiedMotionCommandExecutor.mapPlanFailure(command, status);
    }

    private static final long VIDEO_ENCODE_TIMEOUT_SECONDS = 300L;
    static final int FILTER_COMPLEX_SCRIPT_THRESHOLD = MediaExportFfmpegSupport.FILTER_COMPLEX_SCRIPT_THRESHOLD;

    /** Immutable snapshot of an active unmuted sound track captured on the Cubism UI thread. */
    EditorCommandResult exportSceneAsVideo(final ResolvedEditorFileCommand command) {
        return exportSceneAsVideo(command, MediaFrameExportPipeline::createDefault);
    }

    EditorCommandResult exportSceneAsVideo(
            final ResolvedEditorFileCommand command, final MediaFrameExportPipeline.Factory pipelineFactory) {
        if (!ops.admit(command)) return rejected(command);
        final EditorVideoExportOptions options =
                resolveOptions(command, EditorVideoExportOptions.class, EditorVideoExportOptions.defaults());
        if (options == null) return rejected(command);
        if (options.sceneScope().isMultiScene()) {
            return exportSceneAsVideoBatch(
                    command,
                    options,
                    pipelineFactory,
                    null,
                    null,
                    BatchMediaExportCoordinator.DEFAULT_MAX_IN_FLIGHT_VIDEO_SCENES);
        }
        final VideoRenderStaging staging = renderVideoFramesOnEdt(command, pipelineFactory);
        return staging.immediateResult() != null
                ? staging.immediateResult()
                : encodeRenderedVideoOffEdt(command, staging);
    }

    EditorCommandResult exportSceneAsVideoBatch(
            final ResolvedEditorFileCommand command,
            final EditorVideoExportOptions options,
            final MediaFrameExportPipeline.Factory pipelineFactory,
            final BiFunction<StagedVideoScene<VideoAudioTrackSnapshot>, EditorVideoExportOptions, EditorCommandResult>
                    sceneEncoder,
            final Executor videoEncodeExecutor,
            final int maxInFlightScenes) {
        if (!ops.admit(command)) return rejected(command);
        final BatchSetup<BatchMediaExportCoordinator.PreparedVideoScene<VideoAudioTrackSnapshot>> setup =
                prepareVideoBatchSetup(command, options);
        if (setup.immediateResult() != null) return setup.immediateResult();
        return BatchMediaExportCoordinator.exportVideoBatchPipelined(
                setup.scenes(),
                options,
                executed(command),
                failed(command),
                videoBatchCallbacks(
                        command, setup.mediaProfile(), setup.imageUnpremultiply(), pipelineFactory, sceneEncoder),
                videoEncodeExecutor,
                maxInFlightScenes);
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
        if (options.sceneScope().isMultiScene()) return renderVideoFramesBatchOnEdt(command, options, pipelineFactory);
        if (!hasAllRenderAliases(true)) return VideoRenderStaging.immediate(unavailable(command));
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
        boolean staged = false;
        try {
            tempDir = Files.createTempDirectory("turboism-video-export-");
            final Path stagingDir = tempDir;
            runPipelineSequence(
                    pipelineFactory,
                    "Cubism video render frame",
                    session.handle(),
                    session.imageUnpremultiply(),
                    bounds.toCoordinator(),
                    outputFrameCount,
                    idx -> stagingDir.resolve(String.format(Locale.ROOT, "frame_%06d.png", idx)),
                    MediaFrameExportPipeline.DEFAULT_PNG_QUALITY,
                    true,
                    () -> false);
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
            return VideoRenderStaging.immediate(failed(command));
        } finally {
            try {
                disposeRenderContextOnEdt(
                        "Cubism video render context dispose", session.handle().renderCtx());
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
        final BatchMediaExportCoordinator.RenderSessionHandle renderSession = createRenderSessionOnEdt(
                sceneDoc, bounds.toCoordinator(), transparentBackground, applyPhysicsAndMotionSync, mediaProfile);
        if (renderSession == null) return RenderSession.immediate(failed(command));
        return new RenderSession(null, bounds, imageUnpremultiply, audioTracks, renderSession);
    }

    private boolean hasAllRenderAliases(final boolean requireFps) {
        return ops.sceneContext.hasSceneDocumentAliases() && hasAllMediaRenderAliases(requireFps);
    }

    private boolean hasAllMediaRenderAliases(final boolean requireFps) {
        return (!requireFps || ops.hasAll(MOVIE_INFO_FPS))
                && ops.hasAll(MediaExportContractCatalog.MEDIA_RENDER_ALIASES);
    }

    private boolean hasAllGifExportAliases() {
        return ops.hasAll(MediaExportContractCatalog.GIF_EXPORT_ALIASES);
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
            final ResolvedEditorFileCommand command,
            final EditorVideoExportOptions options,
            final MediaFrameExportPipeline.Factory pipelineFactory) {
        final BatchSetup<BatchMediaExportCoordinator.PreparedVideoScene<VideoAudioTrackSnapshot>> setup =
                prepareVideoBatchSetup(command, options);
        if (setup.immediateResult() != null) return VideoRenderStaging.immediate(setup.immediateResult());
        final BatchMediaExportCoordinator.VideoStageOutcome<VideoAudioTrackSnapshot> outcome =
                BatchMediaExportCoordinator.stageVideoBatch(
                        setup.scenes(),
                        options,
                        videoBatchCallbacks(
                                command, setup.mediaProfile(), setup.imageUnpremultiply(), pipelineFactory, null));
        return outcome.status() != BatchSceneExportPlanner.OutcomeStatus.OK
                ? VideoRenderStaging.immediate(VerifiedMotionCommandExecutor.mapPlanFailure(command, outcome.status()))
                : new VideoRenderStaging(null, null, 0.0, 0.0, 0, 0, options, List.of(), outcome.stagedScenes());
    }

    private BatchSetup<BatchMediaExportCoordinator.PreparedVideoScene<VideoAudioTrackSnapshot>> prepareVideoBatchSetup(
            final ResolvedEditorFileCommand command, final EditorVideoExportOptions options) {
        return prepareBatchSetup(
                command,
                options.sceneScope(),
                "." + options.format().name().toLowerCase(Locale.ROOT),
                true,
                options.applyPhysicsAndMotionSync(),
                options.includeAudio(),
                "Cubism video batch export setup",
                (plan, mediaProfile, imageUnpremultiply) -> {
                    final BatchMediaExportCoordinator.VideoBatchPreparation<VideoAudioTrackSnapshot> prep =
                            BatchMediaExportCoordinator.prepareVideoBatchOnEdt(
                                    plan,
                                    options,
                                    videoBatchCallbacks(command, mediaProfile, imageUnpremultiply, null, null));
                    return prep.status() != BatchSceneExportPlanner.OutcomeStatus.OK
                            ? BatchSetup.immediate(VerifiedMotionCommandExecutor.mapPlanFailure(command, prep.status()))
                            : new BatchSetup<>(null, mediaProfile, imageUnpremultiply, prep.scenes());
                });
    }

    @FunctionalInterface
    private interface BatchPreparer<T> {
        BatchSetup<T> prepare(
                BatchSceneExportPlanner.PlanOutcome plan,
                MediaExportContractCatalog.MediaExportProfile mediaProfile,
                Object imageUnpremultiply);
    }

    private <T> BatchSetup<T> prepareBatchSetup(
            final ResolvedEditorFileCommand command,
            final EditorSceneExportScope scope,
            final String fileExtension,
            final boolean requireFps,
            final boolean applyPhysicsAndMotionSync,
            final boolean includeAudio,
            final String edtLabel,
            final BatchPreparer<T> preparer) {
        if (!command.bundleScoped()) return BatchSetup.immediate(rejected(command));
        if (!VerifiedMotionCommandExecutor.hasBatchSceneExportAliases(ops) || !hasAllMediaRenderAliases(requireFps)) {
            return BatchSetup.immediate(unavailable(command));
        }
        final MediaExportContractCatalog.MediaExportProfile mediaProfile = mediaProfileFor(applyPhysicsAndMotionSync);
        if (mediaProfile == null || (includeAudio && !hasAllAudioExportAliases())) {
            return BatchSetup.immediate(unavailable(command));
        }
        return EdtDispatch.call(edtLabel, () -> {
            final BatchSceneExportPlanner.PlanOutcome plan =
                    VerifiedMotionCommandExecutor.planBatchSceneExport(ops, command, scope, fileExtension);
            if (!plan.ok()) {
                return BatchSetup.immediate(VerifiedMotionCommandExecutor.mapPlanFailure(command, plan.status()));
            }
            final Object imageUnpremultiply = readImageUnpremultiply();
            return imageUnpremultiply == null
                    ? BatchSetup.immediate(unavailable(command))
                    : preparer.prepare(plan, mediaProfile, imageUnpremultiply);
        });
    }

    private boolean hasAllAudioExportAliases() {
        return ops.hasAll(MediaExportContractCatalog.AUDIO_EXPORT_ALIASES);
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
        return collectActiveAudioTracksForSceneOnEdt(scene, bounds.toCoordinator());
    }

    private List<VideoAudioTrackSnapshot> collectActiveAudioTracksForSceneOnEdt(
            final Object scene, final BatchMediaExportCoordinator.SceneBounds bounds) {
        if (scene == null) return List.of();
        final Object rawEntries =
                ops.callSites(ops.resolver).fileSceneAllSoundTracks().invoke(scene);
        if (!(rawEntries instanceof List<?> entries) || entries.isEmpty()) return List.of();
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
            if (!(rawFile instanceof File srcFile)) return null;
            final Path normalizedFile = srcFile.toPath().toAbsolutePath().normalize();
            if (!Files.isRegularFile(normalizedFile) || !Files.isReadable(normalizedFile)) return null;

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
        final Object rawDefault =
                ops.callSites(ops.resolver).fileMediaSoundTrackDefaultVolume().invoke(track);
        final double defaultVolumeDb =
                rawDefault instanceof Number num && Double.isFinite(num.doubleValue()) ? num.doubleValue() : 0.0;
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
                    final MediaExportFfmpegSupport.ResolvedTrackVolume resolved =
                            MediaExportFfmpegSupport.resolveTrackVolume(
                                    rawKeyFrames instanceof int[] keyFrames ? keyFrames : null,
                                    activeStartFrame,
                                    activeEndFrame,
                                    nestedFrameShift,
                                    sceneFps,
                                    evalFrame -> evaluateAttrVolumeDb(defaultVolumeDb, attrVolume, evalFrame));
                    return new TrackVolumeResolution(
                            resolved.constantDb(),
                            resolved.envelope().stream()
                                    .map(p -> new VolumeEnvelopePoint(p.timeSec(), p.volumeDb()))
                                    .toList());
                }
            } catch (RuntimeException ignored) {
                // Fall back to default volume when the sound effect volume attribute is uninitialized.
            }
        }
        return new TrackVolumeResolution(MediaExportFfmpegSupport.clampVolumeDb(defaultVolumeDb), List.of());
    }

    private double evaluateAttrVolumeDb(final double defaultVolumeDb, final Object attrVolume, final int evalFrame) {
        double volumeDb = defaultVolumeDb;
        final Object rawAttrValue =
                ops.callSites(ops.resolver).fileMediaAttrVolumeDoubleValue().invoke(attrVolume, evalFrame);
        if (rawAttrValue instanceof Number num && Double.isFinite(num.doubleValue())) {
            volumeDb += num.doubleValue();
        }
        return MediaExportFfmpegSupport.clampVolumeDb(volumeDb);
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
                    videoBatchCallbacks(command, null, null, null, null));
        }
        final Path tempDir = staging.tempDir();
        try {
            return encodeSingleVideoOffEdt(
                    command,
                    new StagedVideoScene<>(
                            tempDir,
                            command.file(),
                            staging.sceneFps(),
                            staging.outputFps(),
                            staging.startFrame(),
                            staging.sceneTotalFrames(),
                            staging.audioTracks()),
                    staging.options());
        } finally {
            if (tempDir != null) MediaExportFfmpegSupport.deleteDirectoryQuietly(tempDir);
        }
    }

    private BatchMediaExportCoordinator.GifBatchCallbacks gifBatchCallbacks(
            final Object appCtrlImpl, final MediaExportContractCatalog.GifExportContract gifContract) {
        return new BatchMediaExportCoordinator.GifBatchCallbacks() {
            @Override
            public BatchMediaExportCoordinator.SceneBounds resolveBounds(
                    Object doc, int w, int h, double fps, int s, int e) {
                return resolveCoordinatorBounds(doc, w, h, fps, s, e);
            }

            @Override
            public boolean exportSingleGif(
                    Object doc,
                    BatchMediaExportCoordinator.SceneBounds b,
                    Path out,
                    EditorAnimatedGifExportOptions opts) {
                return invokeGifExport(appCtrlImpl, gifContract, doc, b, out, opts);
            }
        };
    }

    private boolean invokeGifExport(
            final Object appCtrlImpl,
            final MediaExportContractCatalog.GifExportContract gifContract,
            final Object sceneDoc,
            final BatchMediaExportCoordinator.SceneBounds bounds,
            final Path outputPath,
            final EditorAnimatedGifExportOptions options) {
        final Object pm = ops.callSites(ops.resolver)
                .fileMediaProgressMonitorDefaultStatic()
                .invokeStatic();
        if (pm == null) return false;
        final Object canvas =
                ops.callSites(ops.resolver).newFileMediaCanvasCreate().construct(bounds.width(), bounds.height());
        final Object list1 =
                ops.callSites(ops.resolver).newFileMediaArrayListCreate().construct();
        final Object list2 =
                ops.callSites(ops.resolver).newFileMediaArrayListCreate().construct();
        final Object[] gifArgs = gifContract.buildArguments(
                appCtrlImpl,
                sceneDoc,
                bounds.startFrame(),
                bounds.endFrame(),
                canvas,
                bounds.width(),
                bounds.height(),
                bounds.outputFps(),
                outputPath.toFile(),
                options,
                pm,
                list1,
                list2);
        return Boolean.TRUE.equals(
                ops.callSites(ops.resolver).fileMediaExportGifStatic().invokeStatic(gifArgs));
    }

    private BatchMediaExportCoordinator.RenderSessionHandle createRenderSessionOnEdt(
            final Object sceneDoc,
            final BatchMediaExportCoordinator.SceneBounds b,
            final boolean transparent,
            final boolean applyPhysicsAndMotionSync,
            final MediaExportContractCatalog.MediaExportProfile mediaProfile) {
        final Object ctx = ops.callSites(ops.resolver)
                .newFileMediaRenderCtxCreate()
                .construct(mediaProfile
                        .renderContext()
                        .buildArguments(
                                sceneDoc, b.width(), b.height(), transparent, applyPhysicsAndMotionSync, false));
        if (ctx == null) return null;
        try {
            return new BatchMediaExportCoordinator.RenderSessionHandle(
                    ctx,
                    ops.callSites(ops.resolver).newFileMediaFrameTimeCreate().construct(b.startFrame()));
        } catch (RuntimeException failure) {
            ops.callSites(ops.resolver).fileMediaRenderCtxDispose().invoke(ctx);
            return null;
        }
    }

    private BatchMediaExportCoordinator.VideoBatchCallbacks<VideoAudioTrackSnapshot> videoBatchCallbacks(
            final ResolvedEditorFileCommand command,
            final MediaExportContractCatalog.MediaExportProfile mediaProfile,
            final Object imageUnpremultiply,
            final MediaFrameExportPipeline.Factory pipelineFactory,
            final BiFunction<StagedVideoScene<VideoAudioTrackSnapshot>, EditorVideoExportOptions, EditorCommandResult>
                    sceneEncoder) {
        return new BatchMediaExportCoordinator.VideoBatchCallbacks<>() {
            @Override
            public BatchMediaExportCoordinator.SceneBounds resolveBounds(
                    Object doc, int w, int h, double fps, int s, int e) {
                return resolveCoordinatorBounds(doc, w, h, fps, s, e);
            }

            @Override
            public BatchMediaExportCoordinator.RenderSessionHandle createRenderSessionOnEdt(
                    Object doc, BatchMediaExportCoordinator.SceneBounds b, boolean transparent, boolean physics) {
                return VerifiedMediaExportCommandExecutor.this.createRenderSessionOnEdt(
                        doc, b, transparent, physics, mediaProfile);
            }

            @Override
            public void runFrameSequenceOffEdt(
                    final BatchMediaExportCoordinator.RenderSessionHandle session,
                    final BatchMediaExportCoordinator.SceneBounds b,
                    final int outputFrameCount,
                    final IntFunction<Path> outputPathResolver,
                    final int quality,
                    final boolean useFastDefault,
                    final BooleanSupplier abortedCheck)
                    throws IOException {
                runPipelineSequence(
                        pipelineFactory,
                        "Cubism batch media render frame",
                        session,
                        imageUnpremultiply,
                        b,
                        outputFrameCount,
                        outputPathResolver,
                        quality,
                        useFastDefault,
                        abortedCheck);
            }

            @Override
            public void disposeRenderContextOnEdt(Object ctx) {
                ops.callSites(ops.resolver).fileMediaRenderCtxDispose().invoke(ctx);
            }

            @Override
            public List<VideoAudioTrackSnapshot> collectAudioTracks(
                    Object src, BatchMediaExportCoordinator.SceneBounds b) {
                return collectActiveAudioTracksForSceneOnEdt(src, b);
            }

            @Override
            public EditorCommandResult encodeSingleScene(
                    StagedVideoScene<VideoAudioTrackSnapshot> sc, EditorVideoExportOptions opts) {
                return sceneEncoder != null ? sceneEncoder.apply(sc, opts) : encodeSingleVideoOffEdt(command, sc, opts);
            }
        };
    }

    private Path runPipelineSequence(
            final MediaFrameExportPipeline.Factory pipelineFactory,
            final String edtLabel,
            final BatchMediaExportCoordinator.RenderSessionHandle session,
            final Object imageUnpremultiply,
            final BatchMediaExportCoordinator.SceneBounds b,
            final int outputFrameCount,
            final IntFunction<Path> outputPathResolver,
            final int quality,
            final boolean useFastDefault,
            final BooleanSupplier abortedCheck)
            throws IOException {
        return MediaFrameExportPipeline.runManagedSequence(
                pipelineFactory,
                b.width(),
                b.height(),
                outputFrameCount,
                idx -> mapOutputFrameToSceneFrame(idx, b.startFrame(), b.endFrame(), b.sceneFps(), b.outputFps()),
                outputPathResolver::apply,
                (sceneFrame, frameFile) -> {
                    if (abortedCheck.getAsBoolean()) throw new CancellationException("Batch media export aborted");
                    return EdtDispatch.call(
                            edtLabel,
                            () -> renderAndCaptureFrameOnEdt(
                                    session.renderCtx(),
                                    session.frameTime(),
                                    sceneFrame,
                                    imageUnpremultiply,
                                    frameFile));
                },
                quality,
                useFastDefault);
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
            final StagedVideoScene<VideoAudioTrackSnapshot> sc,
            final EditorVideoExportOptions options) {
        final List<String> ffmpegCmd = buildVideoEncodeCommand(
                sc.tempDir(),
                sc.outputFile(),
                sc.outputFps(),
                sc.sceneFps(),
                sc.startFrame(),
                sc.sceneTotalFrames(),
                options,
                sc.audioTracks());
        return switch (MediaExportFfmpegSupport.runFfmpegEncode(ffmpegCmd, VIDEO_ENCODE_TIMEOUT_SECONDS)) {
            case EXECUTED -> executed(command);
            case UNAVAILABLE -> unavailable(command);
            case FAILED -> failed(command);
        };
    }

    EditorCommandResult createSceneFromSounds(final List<File> soundFiles, final Optional<String> targetModelName) {
        return createSceneFromSoundsExecutor.execute(soundFiles, targetModelName);
    }

    private MediaFrameExportPipeline.FrameSnapshot renderAndCaptureFrameOnEdt(
            final Object renderCtx,
            final Object frameTime,
            final int sceneFrame,
            final Object imageUnpremultiply,
            final Path fallbackFrameFile) {
        ops.callSites(ops.resolver).fileMediaFrameTimeSet().invoke(frameTime, sceneFrame);
        final Object writableImage =
                ops.callSites(ops.resolver).fileMediaRenderCtxRenderFrame().invoke(renderCtx, frameTime);
        if (writableImage == null) throw new IllegalStateException("Rendered frame image is null");
        final Object bufferedImage = ops.callSites(ops.resolver)
                .fileMediaWritableImageBufferedImage()
                .invoke(writableImage);
        if (bufferedImage == null) throw new IllegalStateException("Rendered frame BufferedImage is null");
        ops.callSites(ops.resolver).fileMediaImageUnpremultiplyApply().invoke(imageUnpremultiply, bufferedImage);
        if (bufferedImage instanceof BufferedImage image) return MediaFrameExportPipeline.captureSnapshot(image);
        ops.callSites(ops.resolver)
                .fileMediaWritableImageWriteImage()
                .invoke(writableImage, fallbackFrameFile.toFile());
        return null;
    }

    private BatchMediaExportCoordinator.SceneBounds resolveCoordinatorBounds(
            final Object doc, final int w, final int h, final double fps, final int s, final int e) {
        final SceneExportBounds b = resolveSceneExportBounds(doc, w, h, fps, s, e);
        return b == null ? null : b.toCoordinator();
    }

    private void disposeRenderContextOnEdt(final String label, final Object renderCtx) {
        if (renderCtx == null) return;
        EdtDispatch.call(label, () -> {
            ops.callSites(ops.resolver).fileMediaRenderCtxDispose().invoke(renderCtx);
            return null;
        });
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
        if (!(rawW instanceof Number wNum) || !(rawH instanceof Number hNum) || movieInfo == null) return null;
        final int width = requestedWidth > 0 ? requestedWidth : wNum.intValue();
        final int height = requestedHeight > 0 ? requestedHeight : hNum.intValue();
        if (width <= 0 || height <= 0) return null;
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
        return startFrame > endFrame
                ? null
                : new SceneExportBounds(width, height, sceneFps, outputFps, startFrame, endFrame);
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

    private record BatchSetup<T>(
            EditorCommandResult immediateResult,
            MediaExportContractCatalog.MediaExportProfile mediaProfile,
            Object imageUnpremultiply,
            List<T> scenes) {
        static <T> BatchSetup<T> immediate(final EditorCommandResult result) {
            return new BatchSetup<>(result, null, null, List.of());
        }
    }

    private record RenderSession(
            EditorCommandResult immediateResult,
            SceneExportBounds bounds,
            Object imageUnpremultiply,
            List<VideoAudioTrackSnapshot> audioTracks,
            BatchMediaExportCoordinator.RenderSessionHandle handle) {
        static RenderSession immediate(final EditorCommandResult result) {
            return new RenderSession(result, null, null, List.of(), null);
        }
    }

    record SceneExportBounds(int width, int height, double sceneFps, double outputFps, int startFrame, int endFrame) {
        int sceneTotalFrames() {
            return endFrame - startFrame + 1;
        }

        BatchMediaExportCoordinator.SceneBounds toCoordinator() {
            return new BatchMediaExportCoordinator.SceneBounds(
                    width, height, sceneFps, outputFps, startFrame, endFrame, sceneTotalFrames());
        }
    }
}
