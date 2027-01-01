package dev.turboism.adapter.cubism.command.batch;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.cubism.command.EditorAnimatedGifExportOptions;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorPngSequenceExportOptions;
import dev.turboism.sdk.cubism.command.EditorVideoExportOptions;
import dev.turboism.ui.host.EdtDispatch;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import java.util.function.IntFunction;

/**
 * Stateless coordinator for multi-scene PNG sequence, animated GIF, and video batch exports.
 *
 * <p>Decouples batch orchestration from {@code VerifiedMediaExportCommandExecutor} while keeping
 * package dependencies strictly acyclic ({@code command} -&gt; {@code command.batch}). Multi-scene
 * PNG sequence and video exports execute off the Swing EDT, bracketing only planning/bounds/audio
 * setup, per-scene render-context lifecycle, and per-frame capture onto the EDT while delegating
 * bounded parallel PNG encoding and duplicate frame copying to the caller's off-EDT frame
 * pipeline. Multi-scene video exports additionally overlap scene frame staging with off-EDT FFmpeg
 * encoding under a bounded {@link Semaphore} backpressure budget and delete each scene's temporary
 * directory immediately after encoding.</p>
 */
public final class BatchMediaExportCoordinator {

    /** Default PNG compression quality hint matching {@code MediaFrameExportPipeline.DEFAULT_PNG_QUALITY}. */
    public static final int DEFAULT_PNG_QUALITY = 100;

    /**
     * Default maximum number of video scenes simultaneously staged or encoding in flight.
     *
     * <p>A budget of {@code 2} allows scene {@code i + 1} to capture and stage frames while scene
     * {@code i} encodes in FFmpeg, while keeping peak temporary disk usage bounded to two scenes.</p>
     */
    public static final int DEFAULT_MAX_IN_FLIGHT_VIDEO_SCENES = 2;

    private static final int VIDEO_ENCODE_WORKERS = 1;
    private static final int VIDEO_ENCODE_QUEUE_CAPACITY = 64;
    private static final Duration VIDEO_ENCODE_IDLE_KEEP_ALIVE = Duration.ofSeconds(30L);
    private static final String VIDEO_ENCODE_THREAD_PREFIX =
            RuntimeThreads.THREAD_NAME_PREFIX + "-media-video-batch-encode";
    private static final ExecutorService SHARED_VIDEO_ENCODE_LANE = RuntimeThreads.boundedElasticLane(
            VIDEO_ENCODE_WORKERS,
            VIDEO_ENCODE_QUEUE_CAPACITY,
            VIDEO_ENCODE_IDLE_KEEP_ALIVE,
            RuntimeThreads.daemonThreads(VIDEO_ENCODE_THREAD_PREFIX));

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

    /**
     * Host render context and reusable frame-time pair created on the Swing EDT for a single scene.
     *
     * @param renderCtx host render context
     * @param frameTime host frame-time object initialized to the scene's start frame
     */
    public record RenderSessionHandle(Object renderCtx, Object frameTime) {}

    /**
     * Preflighted PNG sequence batch entry pairing a planned scene with its resolved bounds.
     *
     * @param scene validated planned scene
     * @param bounds resolved export bounds
     */
    public record PreparedPngScene(BatchSceneExportPlanner.PlannedScene scene, SceneBounds bounds) {}

    /**
     * Preflight outcome for multi-scene PNG sequence export prepared on the Swing EDT.
     *
     * @param status outcome status ({@link BatchSceneExportPlanner.OutcomeStatus#OK} on success)
     * @param scenes immutable list of prepared scenes when {@code status == OK}
     */
    public record PngBatchPreparation(BatchSceneExportPlanner.OutcomeStatus status, List<PreparedPngScene> scenes) {
        /**
         * Defensively copies {@code scenes}.
         *
         * @param status outcome status
         * @param scenes prepared scenes
         */
        public PngBatchPreparation {
            Objects.requireNonNull(status, "status");
            scenes = scenes == null ? List.of() : List.copyOf(scenes);
        }
    }

    /**
     * Preflighted video batch entry pairing a planned scene, resolved bounds, and audio snapshots.
     *
     * @param <A> audio track snapshot type
     * @param scene validated planned scene
     * @param bounds resolved export bounds
     * @param audioTracks immutable list of captured audio track snapshots
     */
    public record PreparedVideoScene<A>(
            BatchSceneExportPlanner.PlannedScene scene, SceneBounds bounds, List<A> audioTracks) {
        /**
         * Defensively copies {@code audioTracks}.
         *
         * @param scene validated planned scene
         * @param bounds resolved export bounds
         * @param audioTracks captured audio track snapshots
         */
        public PreparedVideoScene {
            audioTracks = audioTracks == null ? List.of() : List.copyOf(audioTracks);
        }
    }

    /**
     * Preflight outcome for multi-scene video batch export prepared on the Swing EDT.
     *
     * @param <A> audio track snapshot type
     * @param status outcome status ({@link BatchSceneExportPlanner.OutcomeStatus#OK} on success)
     * @param scenes immutable list of prepared video scenes when {@code status == OK}
     */
    public record VideoBatchPreparation<A>(
            BatchSceneExportPlanner.OutcomeStatus status, List<PreparedVideoScene<A>> scenes) {
        /**
         * Defensively copies {@code scenes}.
         *
         * @param status outcome status
         * @param scenes prepared video scenes
         */
        public VideoBatchPreparation {
            Objects.requireNonNull(status, "status");
            scenes = scenes == null ? List.of() : List.copyOf(scenes);
        }
    }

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

    /** Callbacks for per-step EDT rendering and capture across multiple scenes. */
    public interface PngBatchCallbacks extends BoundsResolver {
        /**
         * Creates a host render context and frame-time object on the Swing EDT for a single scene.
         *
         * @param sceneDoc host {@code CSceneDocument}
         * @param bounds resolved scene bounds
         * @param transparent whether to render with transparent background
         * @param applyPhysicsAndMotionSync whether to apply physics and MotionSync on Cubism 5.2+
         * @return session handle, or {@code null} if render context creation failed
         */
        RenderSessionHandle createRenderSessionOnEdt(
                Object sceneDoc, SceneBounds bounds, boolean transparent, boolean applyPhysicsAndMotionSync);

        /**
         * Runs the bounded off-EDT frame capture and PNG encoding pipeline for a single scene.
         *
         * <p>Implementations bracket each unique scene-frame capture on the Swing EDT, offload PNG
         * encoding and duplicate frame copying to an off-EDT pipeline, and abort/await worker
         * quiescence before throwing on failure.</p>
         *
         * @param session active host render session created on the EDT
         * @param bounds resolved export bounds for the scene
         * @param outputFrameCount total output frames to produce
         * @param outputPathResolver maps each 0-based output index to its destination PNG path
         * @param quality PNG compression quality hint in {@code [1, 100]}
         * @param useFastDefault {@code true} to route supported layouts to {@code FastPngEncoder}
         * @param abortedCheck returns {@code true} if the enclosing batch has been aborted
         * @throws IOException if frame capture, encoding, or duplicate copying fails
         */
        void runFrameSequenceOffEdt(
                RenderSessionHandle session,
                SceneBounds bounds,
                int outputFrameCount,
                IntFunction<Path> outputPathResolver,
                int quality,
                boolean useFastDefault,
                BooleanSupplier abortedCheck)
                throws IOException;

        /**
         * Disposes a host render context on the Swing EDT.
         *
         * @param renderCtx host render context
         */
        void disposeRenderContextOnEdt(Object renderCtx);
    }

    /** Callbacks for exporting animated GIFs across multiple scenes. */
    public interface GifBatchCallbacks extends BoundsResolver {
        /**
         * Invokes the native GIF exporter for a single scene.
         *
         * @param sceneDoc host {@code CSceneDocument}
         * @param bounds resolved export bounds
         * @param outputPath validated destination GIF path
         * @param options animated GIF export options
         * @return {@code true} if the native exporter succeeded
         */
        boolean exportSingleGif(
                Object sceneDoc, SceneBounds bounds, Path outputPath, EditorAnimatedGifExportOptions options);
    }

    /**
     * Callbacks for staging video frames via per-step EDT capture and encoding staged scenes off-EDT.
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
         * Deletes a temporary directory tree quietly.
         *
         * @param tempDir temporary directory to remove
         */
        default void deleteDirectoryQuietly(final Path tempDir) {
            MediaExportFfmpegSupport.deleteDirectoryQuietly(tempDir);
        }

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
     * Resolves bounds and validates bundle write permissions for every planned PNG frame on the
     * Swing EDT before any directory creation or rendering begins.
     *
     * @param plan validated batch export plan
     * @param options PNG sequence export options
     * @param bundleWriteAdmitter predicate validating {@code (bundleRoot, frameFile)} writes
     * @param boundsResolver bounds resolver invoked on the EDT
     * @return preflight preparation outcome
     */
    public static PngBatchPreparation preparePngSequenceBatchOnEdt(
            final BatchSceneExportPlanner.PlanOutcome plan,
            final EditorPngSequenceExportOptions options,
            final BiPredicate<Path, Path> bundleWriteAdmitter,
            final BoundsResolver boundsResolver) {
        final List<BatchSceneExportPlanner.PlannedScene> scenes = plan.scenes();
        final List<PreparedPngScene> prepared = new ArrayList<>(scenes.size());
        final String format = "%s_%0" + options.zeroPadDigits() + "d.png";
        for (final BatchSceneExportPlanner.PlannedScene scene : scenes) {
            final SceneBounds bounds = boundsResolver.resolveBounds(
                    scene.sceneDoc(),
                    options.width(),
                    options.height(),
                    options.fps(),
                    options.startFrame(),
                    options.endFrame());
            if (bounds == null) {
                return new PngBatchPreparation(BatchSceneExportPlanner.OutcomeStatus.INVALID_STATE, List.of());
            }
            final int outputFrameCount = MediaExportFfmpegSupport.computeOutputFrameCount(
                    bounds.sceneTotalFrames(), bounds.sceneFps(), bounds.outputFps());
            for (int outputIndex = 0; outputIndex < outputFrameCount; outputIndex++) {
                final int fileNumber = bounds.startFrame() + outputIndex;
                final Path frameFile = scene.outputPath()
                        .resolve(String.format(Locale.ROOT, format, scene.sanitizedBaseName(), fileNumber));
                if (!bundleWriteAdmitter.test(plan.bundleRoot(), frameFile)) {
                    return new PngBatchPreparation(BatchSceneExportPlanner.OutcomeStatus.REJECTED, List.of());
                }
            }
            prepared.add(new PreparedPngScene(scene, bounds));
        }
        return new PngBatchPreparation(BatchSceneExportPlanner.OutcomeStatus.OK, prepared);
    }

    /**
     * Executes a preflighted multi-scene PNG sequence batch export off the EDT, dispatching only
     * per-scene render-context lifecycle and per-frame capture onto the Swing EDT and offloading
     * PNG encoding and duplicate frame copying to the caller's off-EDT frame pipeline.
     *
     * @param preparedScenes preflighted scenes from {@link #preparePngSequenceBatchOnEdt}
     * @param options PNG sequence export options
     * @param callbacks per-step EDT rendering and off-EDT frame pipeline callbacks
     * @return outcome status ({@link BatchSceneExportPlanner.OutcomeStatus#OK} on success)
     */
    public static BatchSceneExportPlanner.OutcomeStatus exportPngSequenceBatch(
            final List<PreparedPngScene> preparedScenes,
            final EditorPngSequenceExportOptions options,
            final PngBatchCallbacks callbacks) {
        final String format = "%s_%0" + options.zeroPadDigits() + "d.png";
        final boolean useFastDefault = options.quality() == DEFAULT_PNG_QUALITY;
        for (final PreparedPngScene entry : preparedScenes) {
            final BatchSceneExportPlanner.PlannedScene scene = entry.scene();
            final SceneBounds bounds = entry.bounds();
            final int outputFrameCount = MediaExportFfmpegSupport.computeOutputFrameCount(
                    bounds.sceneTotalFrames(), bounds.sceneFps(), bounds.outputFps());
            RenderSessionHandle session = null;
            try {
                Files.createDirectories(scene.outputPath());
                session = EdtDispatch.call(
                        "Cubism PNG sequence batch render context setup",
                        () -> callbacks.createRenderSessionOnEdt(
                                scene.sceneDoc(),
                                bounds,
                                options.transparentBackground(),
                                options.applyPhysicsAndMotionSync()));
                if (session == null || session.renderCtx() == null) {
                    return BatchSceneExportPlanner.OutcomeStatus.FAILED;
                }
                callbacks.runFrameSequenceOffEdt(
                        session,
                        bounds,
                        outputFrameCount,
                        idx -> scene.outputPath()
                                .resolve(String.format(
                                        Locale.ROOT, format, scene.sanitizedBaseName(), bounds.startFrame() + idx)),
                        options.quality(),
                        useFastDefault,
                        () -> false);
            } catch (IOException | RuntimeException failure) {
                return BatchSceneExportPlanner.OutcomeStatus.FAILED;
            } finally {
                if (session != null && session.renderCtx() != null) {
                    final Object renderCtx = session.renderCtx();
                    EdtDispatch.call("Cubism PNG sequence batch render context dispose", () -> {
                        callbacks.disposeRenderContextOnEdt(renderCtx);
                        return null;
                    });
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
     * Staging outcome for multi-scene video frame rendering.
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
     * Resolves bounds and collects active audio track snapshots for all planned video scenes on
     * the Swing EDT before any temporary directory creation or frame rendering begins.
     *
     * @param <A> audio track snapshot type
     * @param plan validated batch export plan
     * @param options video export options
     * @param callbacks bounds and audio callbacks invoked on the EDT
     * @return preflight video batch preparation outcome
     */
    public static <A> VideoBatchPreparation<A> prepareVideoBatchOnEdt(
            final BatchSceneExportPlanner.PlanOutcome plan,
            final EditorVideoExportOptions options,
            final VideoBatchCallbacks<A> callbacks) {
        final List<BatchSceneExportPlanner.PlannedScene> scenes = plan.scenes();
        final List<PreparedVideoScene<A>> prepared = new ArrayList<>(scenes.size());
        for (final BatchSceneExportPlanner.PlannedScene scene : scenes) {
            final SceneBounds bounds = callbacks.resolveBounds(
                    scene.sceneDoc(),
                    options.width(),
                    options.height(),
                    options.fps(),
                    options.startFrame(),
                    options.endFrame());
            if (bounds == null) {
                return new VideoBatchPreparation<>(BatchSceneExportPlanner.OutcomeStatus.INVALID_STATE, List.of());
            }
            final List<A> tracks;
            if (options.includeAudio()) {
                try {
                    tracks = callbacks.collectAudioTracks(scene.sceneSource(), bounds);
                } catch (RuntimeException failure) {
                    return new VideoBatchPreparation<>(BatchSceneExportPlanner.OutcomeStatus.FAILED, List.of());
                }
                if (tracks == null) {
                    return new VideoBatchPreparation<>(BatchSceneExportPlanner.OutcomeStatus.FAILED, List.of());
                }
            } else {
                tracks = List.of();
            }
            prepared.add(new PreparedVideoScene<>(scene, bounds, tracks));
        }
        return new VideoBatchPreparation<>(BatchSceneExportPlanner.OutcomeStatus.OK, prepared);
    }

    /**
     * Stages video frames for all prepared scenes off-EDT using per-step EDT frame capture and
     * off-EDT parallel PNG encoding.
     *
     * @param <A> audio track snapshot type
     * @param preparedScenes preflighted video scenes from {@link #prepareVideoBatchOnEdt}
     * @param options video export options
     * @param callbacks per-step EDT rendering, off-EDT frame pipeline, and cleanup callbacks
     * @return staging outcome containing all staged scenes or a failure status
     */
    public static <A> VideoStageOutcome<A> stageVideoBatch(
            final List<PreparedVideoScene<A>> preparedScenes,
            final EditorVideoExportOptions options,
            final VideoBatchCallbacks<A> callbacks) {
        final List<StagedVideoScene<A>> stagedScenes = new ArrayList<>(preparedScenes.size());
        boolean allStaged = false;
        try {
            for (final PreparedVideoScene<A> prepared : preparedScenes) {
                final StagedVideoScene<A> staged = stageSingleVideoScene(prepared, options, callbacks, () -> false);
                if (staged == null) {
                    return new VideoStageOutcome<>(BatchSceneExportPlanner.OutcomeStatus.FAILED, List.of());
                }
                stagedScenes.add(staged);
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
     * Executes multi-scene video batch export as an event-driven scene-level pipeline using the
     * shared bounded video-encode worker lane and default in-flight scene budget.
     *
     * @param <A> audio track snapshot type
     * @param preparedScenes preflighted video scenes from {@link #prepareVideoBatchOnEdt}
     * @param options video export options
     * @param executedResult result returned when all scenes encode successfully
     * @param failedResult fallback failure result when staging or orchestration fails
     * @param callbacks per-step EDT rendering, FFmpeg encoding, and cleanup callbacks
     * @return {@code executedResult} when all scenes succeed, or the first non-executed result
     */
    public static <A> EditorCommandResult exportVideoBatchPipelined(
            final List<PreparedVideoScene<A>> preparedScenes,
            final EditorVideoExportOptions options,
            final EditorCommandResult executedResult,
            final EditorCommandResult failedResult,
            final VideoBatchCallbacks<A> callbacks) {
        return exportVideoBatchPipelined(
                preparedScenes,
                options,
                executedResult,
                failedResult,
                callbacks,
                SHARED_VIDEO_ENCODE_LANE,
                DEFAULT_MAX_IN_FLIGHT_VIDEO_SCENES);
    }

    /**
     * Executes multi-scene video batch export as an event-driven scene-level pipeline with explicit
     * video-encode executor and bounded {@link Semaphore} backpressure.
     *
     * <p>Each scene's FFmpeg encoding starts immediately once its frames finish staging off-EDT,
     * overlapping with subsequent scene capture/staging up to {@code maxInFlightScenes}. Each
     * scene's temporary frame directory is deleted immediately when its FFmpeg encoding completes
     * (or upon staging/submission failure).</p>
     *
     * @param <A> audio track snapshot type
     * @param preparedScenes preflighted video scenes from {@link #prepareVideoBatchOnEdt}
     * @param options video export options
     * @param executedResult result returned when all scenes encode successfully
     * @param failedResult fallback failure result when staging or orchestration fails
     * @param callbacks per-step EDT rendering, FFmpeg encoding, and cleanup callbacks
     * @param videoEncodeExecutor off-EDT executor running FFmpeg encodes (or {@code null} for shared lane)
     * @param maxInFlightScenes maximum scenes simultaneously staged or encoding (at least {@code 1})
     * @return {@code executedResult} when all scenes succeed, or the first non-executed result
     */
    public static <A> EditorCommandResult exportVideoBatchPipelined(
            final List<PreparedVideoScene<A>> preparedScenes,
            final EditorVideoExportOptions options,
            final EditorCommandResult executedResult,
            final EditorCommandResult failedResult,
            final VideoBatchCallbacks<A> callbacks,
            final Executor videoEncodeExecutor,
            final int maxInFlightScenes) {
        final int sceneBudget = Math.max(1, maxInFlightScenes);
        final Executor encodeExecutor = videoEncodeExecutor != null ? videoEncodeExecutor : SHARED_VIDEO_ENCODE_LANE;
        final Semaphore sceneSlots = new Semaphore(sceneBudget);
        final AtomicBoolean aborted = new AtomicBoolean(false);
        final AtomicReference<EditorCommandResult> firstFailure = new AtomicReference<>();
        final List<CompletableFuture<EditorCommandResult>> encodeFutures = new ArrayList<>(preparedScenes.size());

        for (final PreparedVideoScene<A> prepared : preparedScenes) {
            if (aborted.get()) {
                break;
            }
            try {
                sceneSlots.acquire();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                aborted.set(true);
                firstFailure.compareAndSet(null, failedResult);
                break;
            }
            if (aborted.get()) {
                sceneSlots.release();
                break;
            }

            StagedVideoScene<A> staged = null;
            boolean handedOffToEncoder = false;
            try {
                staged = stageSingleVideoScene(prepared, options, callbacks, aborted::get);
                if (staged == null) {
                    aborted.set(true);
                    firstFailure.compareAndSet(null, failedResult);
                    break;
                }
                final StagedVideoScene<A> readyScene = staged;
                final CompletableFuture<EditorCommandResult> encodeFuture = CompletableFuture.supplyAsync(
                        () -> {
                            try {
                                if (aborted.get()) {
                                    final EditorCommandResult existing = firstFailure.get();
                                    return existing != null ? existing : failedResult;
                                }
                                final EditorCommandResult result = callbacks.encodeSingleScene(readyScene, options);
                                if (result.status() != EditorCommandResult.Status.EXECUTED) {
                                    aborted.set(true);
                                    firstFailure.compareAndSet(null, result);
                                }
                                return result;
                            } catch (RuntimeException failure) {
                                aborted.set(true);
                                firstFailure.compareAndSet(null, failedResult);
                                return failedResult;
                            } finally {
                                if (readyScene.tempDir() != null) {
                                    callbacks.deleteDirectoryQuietly(readyScene.tempDir());
                                }
                                sceneSlots.release();
                            }
                        },
                        encodeExecutor);
                encodeFutures.add(encodeFuture);
                handedOffToEncoder = true;
            } catch (IOException | RuntimeException failure) {
                aborted.set(true);
                firstFailure.compareAndSet(null, failedResult);
                break;
            } finally {
                if (!handedOffToEncoder) {
                    if (staged != null && staged.tempDir() != null) {
                        callbacks.deleteDirectoryQuietly(staged.tempDir());
                    }
                    sceneSlots.release();
                }
            }
        }

        // Always await all submitted background encodes so every temporary directory is deleted
        // and every worker exits before returning to the caller.
        EditorCommandResult firstNonExecuted = null;
        boolean interruptedWhileDraining = false;
        for (final CompletableFuture<EditorCommandResult> future : encodeFutures) {
            while (true) {
                try {
                    final EditorCommandResult result = future.get();
                    if (firstNonExecuted == null
                            && result != null
                            && result.status() != EditorCommandResult.Status.EXECUTED) {
                        firstNonExecuted = result;
                    }
                    break;
                } catch (InterruptedException interrupted) {
                    interruptedWhileDraining = true;
                    aborted.set(true);
                    firstFailure.compareAndSet(null, failedResult);
                } catch (ExecutionException executionException) {
                    FatalErrors.rethrowIfFatal(executionException.getCause());
                    aborted.set(true);
                    firstFailure.compareAndSet(null, failedResult);
                    if (firstNonExecuted == null) {
                        firstNonExecuted = failedResult;
                    }
                    break;
                } catch (CancellationException cancelled) {
                    aborted.set(true);
                    firstFailure.compareAndSet(null, failedResult);
                    if (firstNonExecuted == null) {
                        firstNonExecuted = failedResult;
                    }
                    break;
                }
            }
        }
        if (interruptedWhileDraining) {
            Thread.currentThread().interrupt();
        }
        final EditorCommandResult recordedFailure = firstFailure.get();
        if (recordedFailure != null) {
            return recordedFailure;
        }
        return firstNonExecuted != null ? firstNonExecuted : executedResult;
    }

    private static <A> StagedVideoScene<A> stageSingleVideoScene(
            final PreparedVideoScene<A> prepared,
            final EditorVideoExportOptions options,
            final VideoBatchCallbacks<A> callbacks,
            final BooleanSupplier abortedCheck)
            throws IOException {
        final BatchSceneExportPlanner.PlannedScene scene = prepared.scene();
        final SceneBounds bounds = prepared.bounds();
        final int outputFrameCount = MediaExportFfmpegSupport.computeOutputFrameCount(
                bounds.sceneTotalFrames(), bounds.sceneFps(), bounds.outputFps());
        Path tempDir = null;
        RenderSessionHandle session = null;
        boolean sceneStaged = false;
        try {
            tempDir = Files.createTempDirectory("turboism-video-export-");
            final Path stagingDir = tempDir;
            session = EdtDispatch.call(
                    "Cubism video batch render context setup",
                    () -> callbacks.createRenderSessionOnEdt(
                            scene.sceneDoc(),
                            bounds,
                            options.transparentBackground(),
                            options.applyPhysicsAndMotionSync()));
            if (session == null || session.renderCtx() == null) {
                return null;
            }
            callbacks.runFrameSequenceOffEdt(
                    session,
                    bounds,
                    outputFrameCount,
                    idx -> stagingDir.resolve(String.format(Locale.ROOT, "frame_%06d.png", idx)),
                    DEFAULT_PNG_QUALITY,
                    true,
                    abortedCheck);
            sceneStaged = true;
            return new StagedVideoScene<>(
                    tempDir,
                    scene.outputPath(),
                    bounds.sceneFps(),
                    bounds.outputFps(),
                    bounds.startFrame(),
                    bounds.sceneTotalFrames(),
                    prepared.audioTracks());
        } finally {
            try {
                if (session != null && session.renderCtx() != null) {
                    final Object renderCtx = session.renderCtx();
                    EdtDispatch.call("Cubism video batch render context dispose", () -> {
                        callbacks.disposeRenderContextOnEdt(renderCtx);
                        return null;
                    });
                }
            } finally {
                if (!sceneStaged && tempDir != null) {
                    callbacks.deleteDirectoryQuietly(tempDir);
                }
            }
        }
    }

    /**
     * Encodes all staged scenes sequentially off-EDT, deleting each scene's temporary frame
     * directory immediately after its encode completes and cleaning up any remaining directories on
     * early exit.
     *
     * @param <A> audio track snapshot type
     * @param stagedScenes staged scenes produced by {@link #stageVideoBatch}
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
                final EditorCommandResult result;
                try {
                    result = callbacks.encodeSingleScene(scene, options);
                } finally {
                    if (scene.tempDir() != null) {
                        callbacks.deleteDirectoryQuietly(scene.tempDir());
                    }
                }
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
