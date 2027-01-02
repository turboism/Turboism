package dev.turboism.adapter.cubism.command.batch;

import dev.turboism.sdk.cubism.command.EditorAnimatedGifExportOptions;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorPngSequenceExportOptions;
import dev.turboism.sdk.cubism.command.EditorVideoExportOptions;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiPredicate;

/**
 * Stateless coordinator for multi-scene PNG sequence, animated GIF, and video batch exports.
 *
 * <p>Decouples batch orchestration from {@code VerifiedMediaExportCommandExecutor} while keeping
 * package dependencies strictly acyclic ({@code command} -> {@code command.batch}).</p>
 */
public final class BatchMediaExportCoordinator {

    private BatchMediaExportCoordinator() {}

    /**
     * Resolved frame dimensions and frame-range bounds for a single scene export.
     *
     * @param width target output width in pixels
     * @param height target output height in pixels
     * @param sceneFps native timeline FPS of the scene
     * @param outputFps target export FPS
     * @param startFrame inclusive start frame index
     * @param endFrame inclusive end frame index
     * @param sceneTotalFrames total frame count spanned by the export range
     */
    public record SceneBounds(
            int width,
            int height,
            double sceneFps,
            double outputFps,
            int startFrame,
            int endFrame,
            int sceneTotalFrames) {}

    /** Callbacks supplied by the media export executor to resolve scene bounds. */
    public interface BoundsResolver {
        /**
         * Resolves export bounds for a scene document.
         *
         * @param sceneDoc host {@code CSceneDocument}
         * @param width requested width (0 for scene default)
         * @param height requested height (0 for scene default)
         * @param fps requested FPS (0 for scene default)
         * @param startFrame requested start frame (-1 for scene default)
         * @param endFrame requested end frame (-1 for scene default)
         * @return resolved bounds, or {@code null} when the scene is in an invalid state
         */
        SceneBounds resolveBounds(Object sceneDoc, int width, int height, double fps, int startFrame, int endFrame);
    }

    /** Callbacks for rendering PNG sequence frames across multiple scenes. */
    public interface PngBatchCallbacks extends BoundsResolver {
        /**
         * Creates a host render context for a scene.
         *
         * @param sceneDoc host {@code CSceneDocument}
         * @param width render width
         * @param height render height
         * @param transparent whether to render with transparent background
         * @param applyPhysicsAndMotionSync whether to apply physics and MotionSync on Cubism 5.2+
         * @return host render context, or {@code null} on failure
         */
        Object createRenderContext(
                Object sceneDoc, int width, int height, boolean transparent, boolean applyPhysicsAndMotionSync);

        /**
         * Disposes a host render context.
         *
         * @param renderCtx host render context
         */
        void disposeRenderContext(Object renderCtx);

        /**
         * Constructs a host frame-time object initialized to {@code startFrame}.
         *
         * @param startFrame initial scene frame
         * @return host frame-time object
         */
        Object createFrameTime(int startFrame);

        /**
         * Updates a host frame-time object to {@code sceneFrame}.
         *
         * @param frameTime host frame-time object
         * @param sceneFrame target scene frame
         */
        void setFrameTime(Object frameTime, int sceneFrame);

        /**
         * Renders and writes a single PNG frame with quality settings.
         *
         * @param renderCtx host render context
         * @param frameTime host frame-time object
         * @param frameFile destination PNG path
         * @param quality PNG quality setting
         * @throws IOException if writing fails
         */
        void renderAndWritePng(Object renderCtx, Object frameTime, Path frameFile, int quality) throws IOException;
    }

    /** Single-scene animated GIF export callback. */
    @FunctionalInterface
    public interface SingleGifExporter {
        /**
         * Exports a single scene as an animated GIF.
         *
         * @param sceneDoc host {@code CSceneDocument}
         * @param bounds resolved export bounds
         * @param outputPath validated destination GIF path
         * @param options animated GIF export options
         * @return {@code true} if export succeeded
         */
        boolean exportSingleGif(
                Object sceneDoc, SceneBounds bounds, Path outputPath, EditorAnimatedGifExportOptions options);
    }

    /** Callbacks for exporting animated GIFs across multiple scenes. */
    public interface GifBatchCallbacks extends BoundsResolver {
        /**
         * Exports a single scene as an animated GIF.
         *
         * @param sceneDoc host {@code CSceneDocument}
         * @param bounds resolved export bounds
         * @param outputPath validated destination GIF path
         * @param options animated GIF export options
         * @return {@code true} if export succeeded
         */
        boolean exportSingleGif(
                Object sceneDoc, SceneBounds bounds, Path outputPath, EditorAnimatedGifExportOptions options);

        /**
         * Combines a {@link BoundsResolver} and a {@link SingleGifExporter} into a {@link GifBatchCallbacks} instance.
         *
         * @param resolver scene bounds resolver
         * @param exporter single-scene animated GIF exporter
         * @return composed batch callback adapter
         */
        static GifBatchCallbacks of(final BoundsResolver resolver, final SingleGifExporter exporter) {
            return new GifBatchCallbacks() {
                @Override
                public SceneBounds resolveBounds(Object doc, int w, int h, double fps, int s, int e) {
                    return resolver.resolveBounds(doc, w, h, fps, s, e);
                }

                @Override
                public boolean exportSingleGif(
                        Object doc, SceneBounds bounds, Path out, EditorAnimatedGifExportOptions opts) {
                    return exporter.exportSingleGif(doc, bounds, out, opts);
                }
            };
        }
    }

    /**
     * Callbacks for staging video frames on the EDT and encoding staged scenes off-EDT.
     *
     * @param <A> audio track snapshot type
     */
    public interface VideoBatchCallbacks<A> extends PngBatchCallbacks {
        /**
         * Collects active audio tracks for a scene on the EDT.
         *
         * @param sceneSource host {@code CSceneSource}
         * @param bounds resolved scene bounds
         * @return captured audio tracks, or {@code null} on failure
         */
        List<A> collectAudioTracks(Object sceneSource, SceneBounds bounds);

        /**
         * Renders and writes a single PNG frame for video staging.
         *
         * @param renderCtx host render context
         * @param frameTime host frame-time object
         * @param frameFile destination PNG path
         * @throws IOException if writing fails
         */
        void renderAndWriteVideoFrame(Object renderCtx, Object frameTime, Path frameFile) throws IOException;

        /**
         * Deletes a temporary directory tree quietly.
         *
         * @param tempDir temporary directory to remove
         */
        void deleteDirectoryQuietly(Path tempDir);

        /**
         * Encodes a single staged scene off-EDT.
         *
         * @param scene staged scene descriptor
         * @param options video export options
         * @return command result for that scene
         */
        EditorCommandResult encodeSingleScene(StagedVideoScene<A> scene, EditorVideoExportOptions options);
    }

    /**
     * Executes a multi-scene PNG sequence batch export.
     *
     * @param plan validated batch export plan
     * @param options PNG sequence export options
     * @param bundleWriteAdmitter predicate validating {@code (bundleRoot, frameFile)} writes
     * @param callbacks rendering and bounds callbacks
     * @return outcome status ({@link BatchSceneExportPlanner.OutcomeStatus#OK} on success)
     */
    public static BatchSceneExportPlanner.OutcomeStatus exportPngSequenceBatch(
            final BatchSceneExportPlanner.PlanOutcome plan,
            final EditorPngSequenceExportOptions options,
            final BiPredicate<Path, Path> bundleWriteAdmitter,
            final PngBatchCallbacks callbacks) {
        final List<BatchSceneExportPlanner.PlannedScene> scenes = plan.scenes();
        final List<SceneBounds> allBounds = new ArrayList<>(scenes.size());
        final String format = "%s_%0" + options.zeroPadDigits() + "d.png";
        for (final BatchSceneExportPlanner.PlannedScene scene : scenes) {
            final SceneBounds bounds = callbacks.resolveBounds(
                    scene.sceneDoc(),
                    options.width(),
                    options.height(),
                    options.fps(),
                    options.startFrame(),
                    options.endFrame());
            if (bounds == null) {
                return BatchSceneExportPlanner.OutcomeStatus.INVALID_STATE;
            }
            final int outputFrameCount = MediaExportFfmpegSupport.computeOutputFrameCount(
                    bounds.sceneTotalFrames(), bounds.sceneFps(), bounds.outputFps());
            for (int outputIndex = 0; outputIndex < outputFrameCount; outputIndex++) {
                final int fileNumber = bounds.startFrame() + outputIndex;
                final Path frameFile = scene.outputPath()
                        .resolve(String.format(Locale.ROOT, format, scene.sanitizedBaseName(), fileNumber));
                if (!bundleWriteAdmitter.test(plan.bundleRoot(), frameFile)) {
                    return BatchSceneExportPlanner.OutcomeStatus.REJECTED;
                }
            }
            allBounds.add(bounds);
        }

        for (int i = 0; i < scenes.size(); i++) {
            final BatchSceneExportPlanner.PlannedScene scene = scenes.get(i);
            final SceneBounds bounds = allBounds.get(i);
            Object renderCtx = null;
            try {
                Files.createDirectories(scene.outputPath());
                renderCtx = callbacks.createRenderContext(
                        scene.sceneDoc(),
                        bounds.width(),
                        bounds.height(),
                        options.transparentBackground(),
                        options.applyPhysicsAndMotionSync());
                if (renderCtx == null) {
                    return BatchSceneExportPlanner.OutcomeStatus.FAILED;
                }
                final Object frameTime = callbacks.createFrameTime(bounds.startFrame());
                final int outputFrameCount = MediaExportFfmpegSupport.computeOutputFrameCount(
                        bounds.sceneTotalFrames(), bounds.sceneFps(), bounds.outputFps());
                int lastSceneFrame = Integer.MIN_VALUE;
                Path lastFrameFile = null;
                for (int outputIndex = 0; outputIndex < outputFrameCount; outputIndex++) {
                    final int sceneFrame = MediaExportFfmpegSupport.mapOutputFrameToSceneFrame(
                            outputIndex, bounds.startFrame(), bounds.endFrame(), bounds.sceneFps(), bounds.outputFps());
                    final int fileNumber = bounds.startFrame() + outputIndex;
                    final Path frameFile = scene.outputPath()
                            .resolve(String.format(Locale.ROOT, format, scene.sanitizedBaseName(), fileNumber));
                    if (sceneFrame == lastSceneFrame && lastFrameFile != null) {
                        Files.copy(lastFrameFile, frameFile, StandardCopyOption.REPLACE_EXISTING);
                    } else {
                        callbacks.setFrameTime(frameTime, sceneFrame);
                        callbacks.renderAndWritePng(renderCtx, frameTime, frameFile, options.quality());
                        lastSceneFrame = sceneFrame;
                        lastFrameFile = frameFile;
                    }
                }
            } catch (IOException | RuntimeException failure) {
                return BatchSceneExportPlanner.OutcomeStatus.FAILED;
            } finally {
                if (renderCtx != null) {
                    callbacks.disposeRenderContext(renderCtx);
                }
            }
        }
        return BatchSceneExportPlanner.OutcomeStatus.OK;
    }

    /**
     * Executes a multi-scene animated GIF batch export.
     *
     * @param plan validated batch export plan
     * @param options animated GIF export options
     * @param bundleWriteAdmitter predicate validating {@code (bundleRoot, outputPath)} writes
     * @param callbacks GIF export and bounds callbacks
     * @return outcome status ({@link BatchSceneExportPlanner.OutcomeStatus#OK} on success)
     */
    public static BatchSceneExportPlanner.OutcomeStatus exportAnimatedGifBatch(
            final BatchSceneExportPlanner.PlanOutcome plan,
            final EditorAnimatedGifExportOptions options,
            final BiPredicate<Path, Path> bundleWriteAdmitter,
            final GifBatchCallbacks callbacks) {
        final List<BatchSceneExportPlanner.PlannedScene> scenes = plan.scenes();
        final List<SceneBounds> allBounds = new ArrayList<>(scenes.size());
        for (final BatchSceneExportPlanner.PlannedScene scene : scenes) {
            if (Thread.currentThread().isInterrupted()) {
                return BatchSceneExportPlanner.OutcomeStatus.FAILED;
            }
            final SceneBounds bounds = callbacks.resolveBounds(
                    scene.sceneDoc(),
                    options.width(),
                    options.height(),
                    options.fps(),
                    options.startFrame(),
                    options.endFrame());
            if (bounds == null
                    || bounds.width() <= 0
                    || bounds.height() <= 0
                    || bounds.startFrame() < 0
                    || bounds.endFrame() < bounds.startFrame()) {
                return BatchSceneExportPlanner.OutcomeStatus.INVALID_STATE;
            }
            allBounds.add(bounds);
        }
        try {
            for (int i = 0; i < scenes.size(); i++) {
                if (Thread.currentThread().isInterrupted()) {
                    return BatchSceneExportPlanner.OutcomeStatus.FAILED;
                }
                final BatchSceneExportPlanner.PlannedScene scene = scenes.get(i);
                final SceneBounds bounds = allBounds.get(i);
                if (!bundleWriteAdmitter.test(plan.bundleRoot(), scene.outputPath())) {
                    return BatchSceneExportPlanner.OutcomeStatus.REJECTED;
                }
                if (!callbacks.exportSingleGif(scene.sceneDoc(), bounds, scene.outputPath(), options)) {
                    return BatchSceneExportPlanner.OutcomeStatus.FAILED;
                }
            }
            return BatchSceneExportPlanner.OutcomeStatus.OK;
        } catch (RuntimeException failure) {
            return BatchSceneExportPlanner.OutcomeStatus.FAILED;
        }
    }

    /**
     * Staging outcome for multi-scene video frame rendering on the EDT.
     *
     * @param <A> audio track snapshot type
     * @param status outcome status ({@link BatchSceneExportPlanner.OutcomeStatus#OK} when staged)
     * @param stagedScenes immutable list of staged scenes when {@code status == OK}
     */
    public record VideoStageOutcome<A>(
            BatchSceneExportPlanner.OutcomeStatus status, List<StagedVideoScene<A>> stagedScenes) {
        /**
         * Defensively copies {@code stagedScenes}.
         *
         * @param status outcome status
         * @param stagedScenes immutable list of staged scenes
         */
        public VideoStageOutcome {
            stagedScenes = stagedScenes == null ? List.of() : List.copyOf(stagedScenes);
        }
    }

    /**
     * Renders and stages video frames for all planned scenes on the EDT.
     *
     * @param <A> audio track snapshot type
     * @param plan validated batch export plan
     * @param options video export options
     * @param callbacks rendering, audio, and cleanup callbacks
     * @return staging outcome containing all staged scenes or a failure status
     */
    public static <A> VideoStageOutcome<A> stageVideoBatchOnEdt(
            final BatchSceneExportPlanner.PlanOutcome plan,
            final EditorVideoExportOptions options,
            final VideoBatchCallbacks<A> callbacks) {
        final List<BatchSceneExportPlanner.PlannedScene> scenes = plan.scenes();
        final List<SceneBounds> allBounds = new ArrayList<>(scenes.size());
        final List<List<A>> allAudio = new ArrayList<>(scenes.size());
        for (final BatchSceneExportPlanner.PlannedScene scene : scenes) {
            final SceneBounds bounds = callbacks.resolveBounds(
                    scene.sceneDoc(),
                    options.width(),
                    options.height(),
                    options.fps(),
                    options.startFrame(),
                    options.endFrame());
            if (bounds == null) {
                return new VideoStageOutcome<>(BatchSceneExportPlanner.OutcomeStatus.INVALID_STATE, List.of());
            }
            allBounds.add(bounds);
            if (options.includeAudio()) {
                final List<A> tracks;
                try {
                    tracks = callbacks.collectAudioTracks(scene.sceneSource(), bounds);
                } catch (RuntimeException failure) {
                    return new VideoStageOutcome<>(BatchSceneExportPlanner.OutcomeStatus.FAILED, List.of());
                }
                if (tracks == null) {
                    return new VideoStageOutcome<>(BatchSceneExportPlanner.OutcomeStatus.FAILED, List.of());
                }
                allAudio.add(tracks);
            } else {
                allAudio.add(List.of());
            }
        }

        final List<StagedVideoScene<A>> stagedScenes = new ArrayList<>(scenes.size());
        boolean allStaged = false;
        try {
            for (int i = 0; i < scenes.size(); i++) {
                final BatchSceneExportPlanner.PlannedScene scene = scenes.get(i);
                final SceneBounds bounds = allBounds.get(i);
                Path tempDir = null;
                Object renderCtx = null;
                boolean sceneStaged = false;
                try {
                    tempDir = Files.createTempDirectory("turboism-video-export-");
                    renderCtx = callbacks.createRenderContext(
                            scene.sceneDoc(),
                            bounds.width(),
                            bounds.height(),
                            options.transparentBackground(),
                            options.applyPhysicsAndMotionSync());
                    if (renderCtx == null) {
                        return new VideoStageOutcome<>(BatchSceneExportPlanner.OutcomeStatus.FAILED, List.of());
                    }
                    final Object frameTime = callbacks.createFrameTime(bounds.startFrame());
                    final int outputFrameCount = MediaExportFfmpegSupport.computeOutputFrameCount(
                            bounds.sceneTotalFrames(), bounds.sceneFps(), bounds.outputFps());
                    int lastSceneFrame = Integer.MIN_VALUE;
                    Path lastFrameFile = null;
                    for (int outputIndex = 0; outputIndex < outputFrameCount; outputIndex++) {
                        final int sceneFrame = MediaExportFfmpegSupport.mapOutputFrameToSceneFrame(
                                outputIndex,
                                bounds.startFrame(),
                                bounds.endFrame(),
                                bounds.sceneFps(),
                                bounds.outputFps());
                        final Path frameFile =
                                tempDir.resolve(String.format(Locale.ROOT, "frame_%06d.png", outputIndex));
                        if (sceneFrame == lastSceneFrame && lastFrameFile != null) {
                            Files.copy(lastFrameFile, frameFile, StandardCopyOption.REPLACE_EXISTING);
                        } else {
                            callbacks.setFrameTime(frameTime, sceneFrame);
                            callbacks.renderAndWriteVideoFrame(renderCtx, frameTime, frameFile);
                            lastSceneFrame = sceneFrame;
                            lastFrameFile = frameFile;
                        }
                    }
                    stagedScenes.add(new StagedVideoScene<>(
                            tempDir,
                            scene.outputPath(),
                            bounds.sceneFps(),
                            bounds.outputFps(),
                            bounds.startFrame(),
                            bounds.sceneTotalFrames(),
                            allAudio.get(i)));
                    sceneStaged = true;
                } finally {
                    if (renderCtx != null) {
                        callbacks.disposeRenderContext(renderCtx);
                    }
                    if (!sceneStaged && tempDir != null) {
                        callbacks.deleteDirectoryQuietly(tempDir);
                    }
                }
            }
            allStaged = true;
            return new VideoStageOutcome<>(BatchSceneExportPlanner.OutcomeStatus.OK, stagedScenes);
        } catch (IOException | RuntimeException failure) {
            return new VideoStageOutcome<>(BatchSceneExportPlanner.OutcomeStatus.FAILED, List.of());
        } finally {
            if (!allStaged) {
                for (final StagedVideoScene<A> staged : stagedScenes) {
                    if (staged.tempDir() != null) {
                        callbacks.deleteDirectoryQuietly(staged.tempDir());
                    }
                }
            }
        }
    }

    /**
     * Encodes all staged scenes sequentially off-EDT and always cleans up temporary frame directories.
     *
     * @param <A> audio track snapshot type
     * @param stagedScenes staged scenes produced by {@link #stageVideoBatchOnEdt}
     * @param options video export options
     * @param executedResult result to return when all scenes encode successfully
     * @param callbacks encoding and cleanup callbacks
     * @return {@code executedResult} when all scenes succeed, or the first non-executed result
     */
    public static <A> EditorCommandResult encodeVideoBatchOffEdt(
            final List<StagedVideoScene<A>> stagedScenes,
            final EditorVideoExportOptions options,
            final EditorCommandResult executedResult,
            final VideoBatchCallbacks<A> callbacks) {
        try {
            for (final StagedVideoScene<A> scene : stagedScenes) {
                final EditorCommandResult result = callbacks.encodeSingleScene(scene, options);
                if (result.status() != EditorCommandResult.Status.EXECUTED) {
                    return result;
                }
            }
            return executedResult;
        } finally {
            for (final StagedVideoScene<A> scene : stagedScenes) {
                if (scene.tempDir() != null) {
                    callbacks.deleteDirectoryQuietly(scene.tempDir());
                }
            }
        }
    }
}
