package dev.turboism.adapter.cubism.command;

import static dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.*;

import dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.StagedVideoScene;
import dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.VideoAudioTrackSnapshot;
import dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.VideoRenderStaging;
import dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.VolumeEnvelopePoint;
import dev.turboism.sdk.cubism.command.EditorAnimatedGifExportOptions;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorModelTrackTarget;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorPngSequenceExportOptions;
import dev.turboism.sdk.cubism.command.EditorVideoExportOptions;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;

/** Package-private executor for PNG sequence, animated GIF, video, and sound-scene commands. */
final class VerifiedMediaExportCommandExecutor {

    private final VerifiedEditorFileCommandOperations ops;

    VerifiedMediaExportCommandExecutor(final VerifiedEditorFileCommandOperations ops) {
        this.ops = ops;
    }

    EditorCommandResult exportSceneAsPngSequence(final ResolvedEditorFileCommand command) {
        if (!command.bundleScoped()) return rejected(command);
        if (!ops.admit(command)) return rejected(command);
        final EditorPngSequenceExportOptions options;
        if (command.options().isPresent()) {
            if (!(command.options().get() instanceof EditorPngSequenceExportOptions typed)) {
                return rejected(command);
            }
            options = typed;
        } else {
            options = EditorPngSequenceExportOptions.defaults();
        }
        if (options.sceneScope().isMultiScene()) {
            return exportSceneAsPngSequenceBatch(command, options);
        }
        if (!ops.sceneContext.hasSceneDocumentAliases()
                || !ops.hasAll(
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
                        MEDIA_WRITABLE_IMAGE_WRITE_IMAGE)) {
            return unavailable(command);
        }
        final MediaExportContractCatalog.MediaExportProfile mediaProfile = MediaExportContractCatalog.instance()
                .forVersion(ops.resolver.admittedCubismVersion())
                .orElse(null);
        if (mediaProfile == null) return unavailable(command);
        final Object sceneDoc = ops.activeSceneDocument();
        if (sceneDoc == null) return invalidState(command);
        final SceneExportBounds bounds = resolveSceneExportBounds(
                sceneDoc, options.width(), options.height(), options.fps(), options.startFrame(), options.endFrame());
        if (bounds == null) return invalidState(command);
        final Path target = command.file();
        final Path outputDir;
        final String baseName;
        if (Files.isDirectory(target)) {
            outputDir = target;
            baseName = "frame";
        } else {
            outputDir = target.getParent() != null ? target.getParent() : Path.of(".");
            baseName = stripExtension(
                    target.getFileName() == null
                            ? "frame"
                            : target.getFileName().toString());
        }
        final Object imageUnpremultiply = ops.callSites(ops.resolver)
                .fileMediaImageUnpremultiplyInstanceStaticField()
                .readStatic();
        if (imageUnpremultiply == null) return unavailable(command);
        final Object renderCtx = createRenderContext(
                sceneDoc,
                bounds.width(),
                bounds.height(),
                options.transparentBackground(),
                mediaProfile.renderContext());
        if (renderCtx == null) return failed(command);
        try {
            final Object frameTime =
                    ops.callSites(ops.resolver).newFileMediaFrameTimeCreate().construct(bounds.startFrame());
            final String format = "%s_%0" + options.zeroPadDigits() + "d.png";
            final int outputFrameCount =
                    computeOutputFrameCount(bounds.sceneTotalFrames(), bounds.sceneFps(), bounds.outputFps());
            Path firstFrame = null;
            int lastSceneFrame = Integer.MIN_VALUE;
            Path lastFrameFile = null;
            for (int outputIndex = 0; outputIndex < outputFrameCount; outputIndex++) {
                final int sceneFrame = mapOutputFrameToSceneFrame(
                        outputIndex, bounds.startFrame(), bounds.endFrame(), bounds.sceneFps(), bounds.outputFps());
                final int fileNumber = bounds.startFrame() + outputIndex;
                final Path frameFile = outputDir.resolve(String.format(Locale.ROOT, format, baseName, fileNumber));
                if (sceneFrame == lastSceneFrame && lastFrameFile != null) {
                    Files.copy(lastFrameFile, frameFile, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                } else {
                    ops.callSites(ops.resolver).fileMediaFrameTimeSet().invoke(frameTime, sceneFrame);
                    renderAndWriteFramePngWithQuality(
                            renderCtx, frameTime, imageUnpremultiply, frameFile, options.quality());
                    lastSceneFrame = sceneFrame;
                    lastFrameFile = frameFile;
                }
                if (firstFrame == null) {
                    firstFrame = frameFile;
                }
            }
            if (!Files.isDirectory(target)
                    && firstFrame != null
                    && Files.exists(firstFrame)
                    && !firstFrame.equals(target)) {
                try {
                    Files.copy(firstFrame, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException ignored) {
                    // Sequence files were written to the target directory; best-effort anchor copy.
                }
            }
            return executed(command);
        } catch (IOException | RuntimeException failure) {
            return failed(command);
        } finally {
            ops.callSites(ops.resolver).fileMediaRenderCtxDispose().invoke(renderCtx);
        }
    }

    private EditorCommandResult exportSceneAsPngSequenceBatch(
            final ResolvedEditorFileCommand command, final EditorPngSequenceExportOptions options) {
        if (!BatchSceneExportPlanner.hasRequiredAliases(ops)
                || !ops.hasAll(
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
                        MEDIA_WRITABLE_IMAGE_WRITE_IMAGE)) {
            return unavailable(command);
        }
        final MediaExportContractCatalog.MediaExportProfile mediaProfile = MediaExportContractCatalog.instance()
                .forVersion(ops.resolver.admittedCubismVersion())
                .orElse(null);
        if (mediaProfile == null) return unavailable(command);
        final BatchSceneExportPlanner.PlanResult plan =
                BatchSceneExportPlanner.resolveTargets(ops, command, options.sceneScope(), null);
        if (!plan.ok()) {
            return plan.failureResult();
        }
        final Object imageUnpremultiply = ops.callSites(ops.resolver)
                .fileMediaImageUnpremultiplyInstanceStaticField()
                .readStatic();
        if (imageUnpremultiply == null) return unavailable(command);

        final List<BatchSceneExportPlanner.PlannedScene> scenes = plan.scenes();
        final List<SceneExportBounds> allBounds = new ArrayList<>(scenes.size());
        final String format = "%s_%0" + options.zeroPadDigits() + "d.png";
        for (final BatchSceneExportPlanner.PlannedScene scene : scenes) {
            final SceneExportBounds bounds = resolveSceneExportBounds(
                    scene.sceneDoc(),
                    options.width(),
                    options.height(),
                    options.fps(),
                    options.startFrame(),
                    options.endFrame());
            if (bounds == null) {
                return invalidState(command);
            }
            final int outputFrameCount =
                    computeOutputFrameCount(bounds.sceneTotalFrames(), bounds.sceneFps(), bounds.outputFps());
            for (int outputIndex = 0; outputIndex < outputFrameCount; outputIndex++) {
                final int fileNumber = bounds.startFrame() + outputIndex;
                final Path frameFile = scene.outputPath()
                        .resolve(String.format(Locale.ROOT, format, scene.sanitizedBaseName(), fileNumber));
                if (!EditorFileUsePointGuard.admitBundleWrite(plan.bundleRoot(), frameFile, command.overwritePolicy())
                        .allowed()) {
                    return rejected(command);
                }
            }
            allBounds.add(bounds);
        }

        for (int i = 0; i < scenes.size(); i++) {
            final BatchSceneExportPlanner.PlannedScene scene = scenes.get(i);
            final SceneExportBounds bounds = allBounds.get(i);
            Object renderCtx = null;
            try {
                Files.createDirectories(scene.outputPath());
                renderCtx = createRenderContext(
                        scene.sceneDoc(),
                        bounds.width(),
                        bounds.height(),
                        options.transparentBackground(),
                        mediaProfile.renderContext());
                if (renderCtx == null) return failed(command);
                final Object frameTime = ops.callSites(ops.resolver)
                        .newFileMediaFrameTimeCreate()
                        .construct(bounds.startFrame());
                final int outputFrameCount =
                        computeOutputFrameCount(bounds.sceneTotalFrames(), bounds.sceneFps(), bounds.outputFps());
                int lastSceneFrame = Integer.MIN_VALUE;
                Path lastFrameFile = null;
                for (int outputIndex = 0; outputIndex < outputFrameCount; outputIndex++) {
                    final int sceneFrame = mapOutputFrameToSceneFrame(
                            outputIndex, bounds.startFrame(), bounds.endFrame(), bounds.sceneFps(), bounds.outputFps());
                    final int fileNumber = bounds.startFrame() + outputIndex;
                    final Path frameFile = scene.outputPath()
                            .resolve(String.format(Locale.ROOT, format, scene.sanitizedBaseName(), fileNumber));
                    if (sceneFrame == lastSceneFrame && lastFrameFile != null) {
                        Files.copy(lastFrameFile, frameFile, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    } else {
                        ops.callSites(ops.resolver).fileMediaFrameTimeSet().invoke(frameTime, sceneFrame);
                        renderAndWriteFramePngWithQuality(
                                renderCtx, frameTime, imageUnpremultiply, frameFile, options.quality());
                        lastSceneFrame = sceneFrame;
                        lastFrameFile = frameFile;
                    }
                }
            } catch (IOException | RuntimeException failure) {
                return failed(command);
            } finally {
                if (renderCtx != null) {
                    ops.callSites(ops.resolver).fileMediaRenderCtxDispose().invoke(renderCtx);
                }
            }
        }
        return executed(command);
    }

    EditorCommandResult exportSceneAsAnimatedGif(final ResolvedEditorFileCommand command) {
        if (!ops.admit(command)) return rejected(command);
        final EditorAnimatedGifExportOptions options;
        if (command.options().isPresent()) {
            if (!(command.options().get() instanceof EditorAnimatedGifExportOptions typed)) {
                return rejected(command);
            }
            options = typed;
        } else {
            options = EditorAnimatedGifExportOptions.defaults();
        }
        if (options.sceneScope().isMultiScene()) {
            return exportSceneAsAnimatedGifBatch(command, options);
        }
        if (!ops.sceneContext.hasSceneDocumentAliases()
                || !ops.hasAll(
                        SCENE_MOVIE_INFO,
                        MOVIE_INFO_FPS,
                        MOVIE_INFO_DURATION,
                        MEDIA_APP_CTRL_INSTANCE,
                        MEDIA_SCENE_WIDTH,
                        MEDIA_SCENE_HEIGHT,
                        MEDIA_CANVAS_CREATE,
                        MEDIA_ARRAY_LIST_CREATE,
                        MEDIA_PROGRESS_MONITOR_DEFAULT,
                        MEDIA_EXPORT_GIF)) {
            return unavailable(command);
        }
        final MediaExportContractCatalog.MediaExportProfile mediaProfile = MediaExportContractCatalog.instance()
                .forVersion(ops.resolver.admittedCubismVersion())
                .orElse(null);
        if (mediaProfile == null) return unavailable(command);
        final Object sceneDoc = ops.activeSceneDocument();
        if (sceneDoc == null) return invalidState(command);
        final SceneExportBounds bounds = resolveSceneExportBounds(
                sceneDoc, options.width(), options.height(), options.fps(), options.startFrame(), options.endFrame());
        if (bounds == null
                || bounds.width() <= 0
                || bounds.height() <= 0
                || bounds.startFrame() < 0
                || bounds.endFrame() < bounds.startFrame()) {
            return invalidState(command);
        }
        final Path outputPath = command.file().toAbsolutePath().normalize();
        final Path outputFileName = outputPath.getFileName();
        if (outputFileName == null || !outputFileName.toString().endsWith(".gif") || Files.isDirectory(outputPath)) {
            return failed(command);
        }
        final Path parentDir = outputPath.getParent();
        if (parentDir == null || !Files.isDirectory(parentDir) || !Files.isWritable(parentDir)) {
            return failed(command);
        }
        final Object appCtrlImpl = ops.callSites(ops.resolver)
                .fileMediaAppCtrlInstanceStaticField()
                .readStatic();
        if (appCtrlImpl == null) return unavailable(command);
        try {
            final Object progressMonitor = ops.callSites(ops.resolver)
                    .fileMediaProgressMonitorDefaultStatic()
                    .invokeStatic();
            if (progressMonitor == null) {
                return failed(command);
            }
            final Object canvas =
                    ops.callSites(ops.resolver).newFileMediaCanvasCreate().construct(bounds.width(), bounds.height());
            final Object list1 =
                    ops.callSites(ops.resolver).newFileMediaArrayListCreate().construct();
            final Object list2 =
                    ops.callSites(ops.resolver).newFileMediaArrayListCreate().construct();
            final MediaExportContractCatalog.GifExportContract gifContract = mediaProfile.gifExport();
            final Object[] gifArgs = new Object[gifContract.parameterCount()];
            gifArgs[gifContract.appCtrlArgIndex()] = appCtrlImpl;
            gifArgs[gifContract.sceneDocArgIndex()] = sceneDoc;
            gifArgs[gifContract.startFrameArgIndex()] = bounds.startFrame();
            gifArgs[gifContract.endFrameArgIndex()] = bounds.endFrame();
            gifArgs[gifContract.canvasArgIndex()] = canvas;
            gifArgs[gifContract.widthArgIndex()] = bounds.width();
            gifArgs[gifContract.heightArgIndex()] = bounds.height();
            gifArgs[gifContract.roundedFpsArgIndex()] = (int) Math.max(1L, Math.round(bounds.outputFps()));
            gifArgs[gifContract.outputFileArgIndex()] = outputPath.toFile();
            gifArgs[gifContract.loopCountArgIndex()] = options.loop() ? 0 : 1;
            gifArgs[gifContract.qualityArgIndex()] = options.quality();
            for (final int falseFlagIndex : gifContract.falseFlagArgIndices()) {
                gifArgs[falseFlagIndex] = Boolean.FALSE;
            }
            gifArgs[gifContract.transparentBackgroundArgIndex()] = options.transparentBackground();
            gifArgs[gifContract.fpsArgIndex()] = bounds.outputFps();
            gifArgs[gifContract.progressMonitorArgIndex()] = progressMonitor;
            gifArgs[gifContract.firstListArgIndex()] = list1;
            gifArgs[gifContract.secondListArgIndex()] = list2;
            final Object rawResult =
                    ops.callSites(ops.resolver).fileMediaExportGifStatic().invokeStatic(gifArgs);
            return Boolean.TRUE.equals(rawResult) ? executed(command) : failed(command);
        } catch (RuntimeException failure) {
            return failed(command);
        }
    }

    private EditorCommandResult exportSceneAsAnimatedGifBatch(
            final ResolvedEditorFileCommand command, final EditorAnimatedGifExportOptions options) {
        if (!command.bundleScoped()) return rejected(command);
        if (!BatchSceneExportPlanner.hasRequiredAliases(ops)
                || !ops.hasAll(
                        SCENE_MOVIE_INFO,
                        MOVIE_INFO_FPS,
                        MOVIE_INFO_DURATION,
                        MEDIA_APP_CTRL_INSTANCE,
                        MEDIA_SCENE_WIDTH,
                        MEDIA_SCENE_HEIGHT,
                        MEDIA_CANVAS_CREATE,
                        MEDIA_ARRAY_LIST_CREATE,
                        MEDIA_PROGRESS_MONITOR_DEFAULT,
                        MEDIA_EXPORT_GIF)) {
            return unavailable(command);
        }
        final MediaExportContractCatalog.MediaExportProfile mediaProfile = MediaExportContractCatalog.instance()
                .forVersion(ops.resolver.admittedCubismVersion())
                .orElse(null);
        if (mediaProfile == null) return unavailable(command);
        final Object appCtrlImpl = ops.callSites(ops.resolver)
                .fileMediaAppCtrlInstanceStaticField()
                .readStatic();
        if (appCtrlImpl == null) return unavailable(command);

        final BatchSceneExportPlanner.PlanResult plan =
                BatchSceneExportPlanner.resolveTargets(ops, command, options.sceneScope(), ".gif");
        if (!plan.ok()) {
            return plan.failureResult();
        }
        final List<BatchSceneExportPlanner.PlannedScene> scenes = plan.scenes();
        final List<SceneExportBounds> allBounds = new ArrayList<>(scenes.size());
        for (final BatchSceneExportPlanner.PlannedScene scene : scenes) {
            final SceneExportBounds bounds = resolveSceneExportBounds(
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
                return invalidState(command);
            }
            allBounds.add(bounds);
        }

        final MediaExportContractCatalog.GifExportContract gifContract = mediaProfile.gifExport();
        try {
            for (int i = 0; i < scenes.size(); i++) {
                final BatchSceneExportPlanner.PlannedScene scene = scenes.get(i);
                final SceneExportBounds bounds = allBounds.get(i);
                if (!EditorFileUsePointGuard.admitBundleWrite(
                                plan.bundleRoot(), scene.outputPath(), command.overwritePolicy())
                        .allowed()) {
                    return rejected(command);
                }
                final Object progressMonitor = ops.callSites(ops.resolver)
                        .fileMediaProgressMonitorDefaultStatic()
                        .invokeStatic();
                if (progressMonitor == null) {
                    return failed(command);
                }
                final Object canvas = ops.callSites(ops.resolver)
                        .newFileMediaCanvasCreate()
                        .construct(bounds.width(), bounds.height());
                final Object list1 = ops.callSites(ops.resolver)
                        .newFileMediaArrayListCreate()
                        .construct();
                final Object list2 = ops.callSites(ops.resolver)
                        .newFileMediaArrayListCreate()
                        .construct();
                final Object[] gifArgs = new Object[gifContract.parameterCount()];
                gifArgs[gifContract.appCtrlArgIndex()] = appCtrlImpl;
                gifArgs[gifContract.sceneDocArgIndex()] = scene.sceneDoc();
                gifArgs[gifContract.startFrameArgIndex()] = bounds.startFrame();
                gifArgs[gifContract.endFrameArgIndex()] = bounds.endFrame();
                gifArgs[gifContract.canvasArgIndex()] = canvas;
                gifArgs[gifContract.widthArgIndex()] = bounds.width();
                gifArgs[gifContract.heightArgIndex()] = bounds.height();
                gifArgs[gifContract.roundedFpsArgIndex()] = (int) Math.max(1L, Math.round(bounds.outputFps()));
                gifArgs[gifContract.outputFileArgIndex()] = scene.outputPath().toFile();
                gifArgs[gifContract.loopCountArgIndex()] = options.loop() ? 0 : 1;
                gifArgs[gifContract.qualityArgIndex()] = options.quality();
                for (final int falseFlagIndex : gifContract.falseFlagArgIndices()) {
                    gifArgs[falseFlagIndex] = Boolean.FALSE;
                }
                gifArgs[gifContract.transparentBackgroundArgIndex()] = options.transparentBackground();
                gifArgs[gifContract.fpsArgIndex()] = bounds.outputFps();
                gifArgs[gifContract.progressMonitorArgIndex()] = progressMonitor;
                gifArgs[gifContract.firstListArgIndex()] = list1;
                gifArgs[gifContract.secondListArgIndex()] = list2;
                final Object rawResult =
                        ops.callSites(ops.resolver).fileMediaExportGifStatic().invokeStatic(gifArgs);
                if (!Boolean.TRUE.equals(rawResult)) {
                    return failed(command);
                }
            }
            return executed(command);
        } catch (RuntimeException failure) {
            return failed(command);
        }
    }

    private static final long VIDEO_ENCODE_TIMEOUT_SECONDS = 300L;
    private static final double MIN_AUDIO_VOLUME_DB = -96.0;
    private static final double MAX_AUDIO_VOLUME_DB = 24.0;
    private static final double VOLUME_CONSTANT_EPSILON_DB = 1e-4;
    private static final double VOLUME_ENVELOPE_EPSILON_DB = 1e-3;
    private static final double FPS_EQUALITY_EPSILON = 1e-9;
    static final int FILTER_COMPLEX_SCRIPT_THRESHOLD = 4096;
    private static final int ALOOP_MAX_SIZE_SAMPLES = Integer.MAX_VALUE;
    private static final String PNG_FORMAT_NAME = "png";
    private static final int PNG_QUALITY_MIN = 1;
    private static final int PNG_QUALITY_MAX = 100;
    private static final float IMAGEIO_MIN_COMPRESSION_QUALITY = 0.0f;
    private static final float IMAGEIO_MAX_COMPRESSION_QUALITY = 1.0f;
    private static final String FILTER_COMPLEX_SCRIPT_FILE_NAME = "filter_complex.txt";
    private static final String DECIMAL_3_FORMAT = "%.3f";
    private static final String DECIMAL_6_FORMAT = "%.6f";
    private static final String VOLUME_DB_FORMAT = "%.3fdB";
    private static final int DB_AMPLITUDE_DIVISOR = 20;
    private static final String UNITY_LINEAR_GAIN_EXPRESSION = "1.0";
    private static final double MILLIS_PER_SECOND = 1000.0;

    /** Immutable snapshot of an active unmuted sound track captured on the Cubism UI thread. */
    EditorCommandResult exportSceneAsVideo(final ResolvedEditorFileCommand command) {
        final VideoRenderStaging staging = renderVideoFramesOnEdt(command);
        if (staging.immediateResult() != null) {
            return staging.immediateResult();
        }
        return encodeRenderedVideoOffEdt(command, staging);
    }

    /** Renders scene PNG frames and captures active audio snapshots on the Cubism UI thread before encoding. */
    VideoRenderStaging renderVideoFramesOnEdt(final ResolvedEditorFileCommand command) {
        if (!ops.admit(command)) return VideoRenderStaging.immediate(rejected(command));
        final EditorVideoExportOptions options;
        if (command.options().isPresent()) {
            if (!(command.options().get() instanceof EditorVideoExportOptions typed)) {
                return VideoRenderStaging.immediate(rejected(command));
            }
            options = typed;
        } else {
            options = EditorVideoExportOptions.defaults();
        }
        if (options.sceneScope().isMultiScene()) {
            return renderVideoFramesBatchOnEdt(command, options);
        }
        if (!ops.sceneContext.hasSceneDocumentAliases()
                || !ops.hasAll(
                        SCENE_MOVIE_INFO,
                        MOVIE_INFO_FPS,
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
                        MEDIA_WRITABLE_IMAGE_WRITE_IMAGE)) {
            return VideoRenderStaging.immediate(unavailable(command));
        }
        final MediaExportContractCatalog.MediaExportProfile mediaProfile = MediaExportContractCatalog.instance()
                .forVersion(ops.resolver.admittedCubismVersion())
                .orElse(null);
        if (mediaProfile == null) return VideoRenderStaging.immediate(unavailable(command));
        if (options.includeAudio() && !hasAllAudioExportAliases()) {
            return VideoRenderStaging.immediate(unavailable(command));
        }
        final Object sceneDoc = ops.activeSceneDocument();
        if (sceneDoc == null) return VideoRenderStaging.immediate(invalidState(command));
        final SceneExportBounds bounds = resolveSceneExportBounds(
                sceneDoc, options.width(), options.height(), options.fps(), options.startFrame(), options.endFrame());
        if (bounds == null) return VideoRenderStaging.immediate(invalidState(command));
        final Object imageUnpremultiply = ops.callSites(ops.resolver)
                .fileMediaImageUnpremultiplyInstanceStaticField()
                .readStatic();
        if (imageUnpremultiply == null) return VideoRenderStaging.immediate(unavailable(command));
        final List<VideoAudioTrackSnapshot> audioTracks;
        if (options.includeAudio()) {
            try {
                audioTracks = collectActiveAudioTracksOnEdt(sceneDoc, bounds);
            } catch (RuntimeException failure) {
                return VideoRenderStaging.immediate(failed(command));
            }
            if (audioTracks == null) {
                return VideoRenderStaging.immediate(failed(command));
            }
        } else {
            audioTracks = List.of();
        }
        Path tempDir = null;
        Object renderCtx = null;
        boolean staged = false;
        try {
            tempDir = Files.createTempDirectory("turboism-video-export-");
            renderCtx = createRenderContext(
                    sceneDoc,
                    bounds.width(),
                    bounds.height(),
                    options.transparentBackground(),
                    mediaProfile.renderContext());
            if (renderCtx == null) return VideoRenderStaging.immediate(failed(command));
            final Object frameTime =
                    ops.callSites(ops.resolver).newFileMediaFrameTimeCreate().construct(bounds.startFrame());
            final int outputFrameCount =
                    computeOutputFrameCount(bounds.sceneTotalFrames(), bounds.sceneFps(), bounds.outputFps());
            int lastSceneFrame = Integer.MIN_VALUE;
            Path lastFrameFile = null;
            for (int outputIndex = 0; outputIndex < outputFrameCount; outputIndex++) {
                final int sceneFrame = mapOutputFrameToSceneFrame(
                        outputIndex, bounds.startFrame(), bounds.endFrame(), bounds.sceneFps(), bounds.outputFps());
                final Path frameFile = tempDir.resolve(String.format(Locale.ROOT, "frame_%06d.png", outputIndex));
                if (sceneFrame == lastSceneFrame && lastFrameFile != null) {
                    Files.copy(lastFrameFile, frameFile, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                } else {
                    ops.callSites(ops.resolver).fileMediaFrameTimeSet().invoke(frameTime, sceneFrame);
                    renderAndWriteFramePng(renderCtx, frameTime, imageUnpremultiply, frameFile);
                    lastSceneFrame = sceneFrame;
                    lastFrameFile = frameFile;
                }
            }
            staged = true;
            return new VideoRenderStaging(
                    null,
                    tempDir,
                    bounds.sceneFps(),
                    bounds.outputFps(),
                    bounds.startFrame(),
                    bounds.sceneTotalFrames(),
                    options,
                    audioTracks);
        } catch (IOException | RuntimeException failure) {
            return VideoRenderStaging.immediate(failed(command));
        } finally {
            if (renderCtx != null) {
                ops.callSites(ops.resolver).fileMediaRenderCtxDispose().invoke(renderCtx);
            }
            if (!staged && tempDir != null) {
                deleteDirectoryQuietly(tempDir);
            }
        }
    }

    private VideoRenderStaging renderVideoFramesBatchOnEdt(
            final ResolvedEditorFileCommand command, final EditorVideoExportOptions options) {
        if (!command.bundleScoped()) return VideoRenderStaging.immediate(rejected(command));
        if (!BatchSceneExportPlanner.hasRequiredAliases(ops)
                || !ops.hasAll(
                        SCENE_MOVIE_INFO,
                        MOVIE_INFO_FPS,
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
                        MEDIA_WRITABLE_IMAGE_WRITE_IMAGE)) {
            return VideoRenderStaging.immediate(unavailable(command));
        }
        final MediaExportContractCatalog.MediaExportProfile mediaProfile = MediaExportContractCatalog.instance()
                .forVersion(ops.resolver.admittedCubismVersion())
                .orElse(null);
        if (mediaProfile == null) return VideoRenderStaging.immediate(unavailable(command));
        if (options.includeAudio() && !hasAllAudioExportAliases()) {
            return VideoRenderStaging.immediate(unavailable(command));
        }
        final String containerExtension =
                switch (options.format()) {
                    case MP4 -> ".mp4";
                    case MOV -> ".mov";
                    case WEBM -> ".webm";
                };
        final BatchSceneExportPlanner.PlanResult plan =
                BatchSceneExportPlanner.resolveTargets(ops, command, options.sceneScope(), containerExtension);
        if (!plan.ok()) {
            return VideoRenderStaging.immediate(plan.failureResult());
        }
        final Object imageUnpremultiply = ops.callSites(ops.resolver)
                .fileMediaImageUnpremultiplyInstanceStaticField()
                .readStatic();
        if (imageUnpremultiply == null) return VideoRenderStaging.immediate(unavailable(command));

        final List<BatchSceneExportPlanner.PlannedScene> scenes = plan.scenes();
        final List<SceneExportBounds> allBounds = new ArrayList<>(scenes.size());
        final List<List<VideoAudioTrackSnapshot>> allAudio = new ArrayList<>(scenes.size());
        for (final BatchSceneExportPlanner.PlannedScene scene : scenes) {
            final SceneExportBounds bounds = resolveSceneExportBounds(
                    scene.sceneDoc(),
                    options.width(),
                    options.height(),
                    options.fps(),
                    options.startFrame(),
                    options.endFrame());
            if (bounds == null) {
                return VideoRenderStaging.immediate(invalidState(command));
            }
            allBounds.add(bounds);
            if (options.includeAudio()) {
                final List<VideoAudioTrackSnapshot> tracks;
                try {
                    tracks = collectActiveAudioTracksForSceneOnEdt(scene.sceneSource(), bounds);
                } catch (RuntimeException failure) {
                    return VideoRenderStaging.immediate(failed(command));
                }
                if (tracks == null) {
                    return VideoRenderStaging.immediate(failed(command));
                }
                allAudio.add(tracks);
            } else {
                allAudio.add(List.of());
            }
        }

        final List<StagedVideoScene> stagedScenes = new ArrayList<>(scenes.size());
        boolean allStaged = false;
        try {
            for (int i = 0; i < scenes.size(); i++) {
                final BatchSceneExportPlanner.PlannedScene scene = scenes.get(i);
                final SceneExportBounds bounds = allBounds.get(i);
                Path tempDir = null;
                Object renderCtx = null;
                boolean sceneStaged = false;
                try {
                    tempDir = Files.createTempDirectory("turboism-video-export-");
                    renderCtx = createRenderContext(
                            scene.sceneDoc(),
                            bounds.width(),
                            bounds.height(),
                            options.transparentBackground(),
                            mediaProfile.renderContext());
                    if (renderCtx == null) {
                        return VideoRenderStaging.immediate(failed(command));
                    }
                    final Object frameTime = ops.callSites(ops.resolver)
                            .newFileMediaFrameTimeCreate()
                            .construct(bounds.startFrame());
                    final int outputFrameCount =
                            computeOutputFrameCount(bounds.sceneTotalFrames(), bounds.sceneFps(), bounds.outputFps());
                    int lastSceneFrame = Integer.MIN_VALUE;
                    Path lastFrameFile = null;
                    for (int outputIndex = 0; outputIndex < outputFrameCount; outputIndex++) {
                        final int sceneFrame = mapOutputFrameToSceneFrame(
                                outputIndex,
                                bounds.startFrame(),
                                bounds.endFrame(),
                                bounds.sceneFps(),
                                bounds.outputFps());
                        final Path frameFile =
                                tempDir.resolve(String.format(Locale.ROOT, "frame_%06d.png", outputIndex));
                        if (sceneFrame == lastSceneFrame && lastFrameFile != null) {
                            Files.copy(lastFrameFile, frameFile, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                        } else {
                            ops.callSites(ops.resolver).fileMediaFrameTimeSet().invoke(frameTime, sceneFrame);
                            renderAndWriteFramePng(renderCtx, frameTime, imageUnpremultiply, frameFile);
                            lastSceneFrame = sceneFrame;
                            lastFrameFile = frameFile;
                        }
                    }
                    stagedScenes.add(new StagedVideoScene(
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
                        ops.callSites(ops.resolver).fileMediaRenderCtxDispose().invoke(renderCtx);
                    }
                    if (!sceneStaged && tempDir != null) {
                        deleteDirectoryQuietly(tempDir);
                    }
                }
            }
            allStaged = true;
            return VideoRenderStaging.batch(options, stagedScenes);
        } catch (IOException | RuntimeException failure) {
            return VideoRenderStaging.immediate(failed(command));
        } finally {
            if (!allStaged) {
                for (final StagedVideoScene staged : stagedScenes) {
                    if (staged.tempDir() != null) {
                        deleteDirectoryQuietly(staged.tempDir());
                    }
                }
            }
        }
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
            if (Boolean.TRUE.equals(
                    ops.callSites(ops.resolver).fileMediaTrackMute().invoke(track))) continue;
            final boolean visibleInHierarchy = Boolean.TRUE.equals(ops.callSites(ops.resolver)
                    .fileMediaTrackVisibleInHierarchy()
                    .invoke(track));
            final boolean soloOrVisible = Boolean.TRUE.equals(
                    ops.callSites(ops.resolver).fileMediaTrackSoloOrVisible().invoke(track));
            if (!visibleInHierarchy || !soloOrVisible) continue;

            final Object parentSceneTrack = ops.callSites(ops.resolver)
                    .fileMediaSoundTrackEntryParentSceneTrack()
                    .invoke(entry);
            if (parentSceneTrack != null) {
                if (Boolean.TRUE.equals(
                        ops.callSites(ops.resolver).fileMediaTrackMute().invoke(parentSceneTrack))) continue;
                final boolean parentVisible = Boolean.TRUE.equals(ops.callSites(ops.resolver)
                        .fileMediaTrackVisibleInHierarchy()
                        .invoke(parentSceneTrack));
                final boolean parentSoloOrVisible = Boolean.TRUE.equals(ops.callSites(ops.resolver)
                        .fileMediaTrackSoloOrVisible()
                        .invoke(parentSceneTrack));
                if (!parentVisible || !parentSoloOrVisible) continue;
            }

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
        if (samples.length == 0) {
            return List.of();
        }
        if (samples.length == 1) {
            return List.of(new VolumeEnvelopePoint(0.0, samples[0]));
        }
        final List<Integer> keptIndices = new ArrayList<>();
        keptIndices.add(0);
        int anchorIndex = 0;
        for (int i = 1; i < samples.length - 1; i++) {
            final double y0 = samples[anchorIndex];
            final double yNext = samples[i + 1];
            final double expected = y0 + (yNext - y0) * ((double) (i - anchorIndex) / (double) ((i + 1) - anchorIndex));
            if (Math.abs(samples[i] - expected) > VOLUME_ENVELOPE_EPSILON_DB) {
                keptIndices.add(i);
                anchorIndex = i;
            }
        }
        keptIndices.add(samples.length - 1);
        final List<VolumeEnvelopePoint> points = new ArrayList<>(keptIndices.size());
        for (final int index : keptIndices) {
            points.add(new VolumeEnvelopePoint(index / sceneFps, samples[index]));
        }
        return List.copyOf(points);
    }

    private static int asInt(final Object raw, final int fallback) {
        return raw instanceof Number num ? num.intValue() : fallback;
    }

    /** Encodes staged PNG frames and audio snapshots through ffmpeg off the UI thread with a bounded timeout. */
    EditorCommandResult encodeRenderedVideoOffEdt(
            final ResolvedEditorFileCommand command, final VideoRenderStaging staging) {
        if (!staging.batchScenes().isEmpty()) {
            return encodeRenderedVideoBatchOffEdt(command, staging);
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
                deleteDirectoryQuietly(tempDir);
            }
        }
    }

    private EditorCommandResult encodeRenderedVideoBatchOffEdt(
            final ResolvedEditorFileCommand command, final VideoRenderStaging staging) {
        try {
            for (final StagedVideoScene scene : staging.batchScenes()) {
                final EditorCommandResult result = encodeSingleVideoOffEdt(
                        command,
                        scene.tempDir(),
                        scene.outputFile(),
                        scene.outputFps(),
                        scene.sceneFps(),
                        scene.startFrame(),
                        scene.sceneTotalFrames(),
                        staging.options(),
                        scene.audioTracks());
                if (result.status() != EditorCommandResult.Status.EXECUTED) {
                    return result;
                }
            }
            return executed(command);
        } finally {
            for (final StagedVideoScene scene : staging.batchScenes()) {
                if (scene.tempDir() != null) {
                    deleteDirectoryQuietly(scene.tempDir());
                }
            }
        }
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
        try {
            final List<String> ffmpegCmd = buildVideoEncodeCommand(
                    tempDir, outputFile, outputFps, sceneFps, startFrame, sceneTotalFrames, options, audioTracks);
            final Process process;
            try {
                process = new ProcessBuilder(ffmpegCmd)
                        .redirectErrorStream(true)
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .start();
            } catch (IOException launchFailure) {
                return unavailable(command);
            }
            final boolean finished =
                    process.waitFor(VIDEO_ENCODE_TIMEOUT_SECONDS, java.util.concurrent.TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return failed(command);
            }
            return process.exitValue() == 0 ? executed(command) : failed(command);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return failed(command);
        } catch (RuntimeException failure) {
            return failed(command);
        }
    }

    EditorCommandResult createSceneFromSounds(final List<File> soundFiles, final Optional<String> targetModelName) {
        final String commandId = EditorParameterizedCommand.CREATE_SCENE_FROM_SOUNDS.id();
        if (soundFiles == null || soundFiles.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId);
        }
        for (final File soundFile : soundFiles) {
            if (soundFile == null) {
                return new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId);
            }
        }
        if (!ops.sceneContext.hasSceneAnimationAliases()
                || !ops.hasAll(
                        ANIMATION_CURRENT_SCENE,
                        ANIMATION_RESOURCE_MANAGER,
                        RESOURCE_MANAGER_GET_RESOURCE_FOR,
                        RESOURCE_MANAGER_ROOT_GROUP,
                        RESOURCE_LINKED_SOUND,
                        RESOURCE_LINKED_SOUND_CREATE,
                        RESOURCE_GROUP_ADD,
                        SCENE_ALL_TRACKS,
                        TRACK_LIVE2D_MODEL,
                        TRACK_RESOURCE_REF,
                        CREATE_SCENE_FROM_SOUNDS_INSTANCE,
                        CREATE_SCENE_FROM_SOUNDS_EXECUTE)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, commandId);
        }
        final Object app = ops.appInstance();
        if (app == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final Object animation = ops.sceneContext.activeAnimation();
        if (animation == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final Object resourceManager =
                ops.callSites(ops.resolver).fileAnimationResourceManager().invoke(animation);
        if (resourceManager == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final Object rootGroup =
                ops.callSites(ops.resolver).fileResourceManagerRootGroup().invoke(resourceManager);
        if (rootGroup == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final EditorModelTrackTarget target = targetModelName.isPresent()
                ? EditorModelTrackTarget.byId(targetModelName.get())
                : EditorModelTrackTarget.first();
        final Object modelTrack = ops.resolveLive2DModelTrack(target);
        if (modelTrack == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final Object linkedModel =
                ops.callSites(ops.resolver).fileTrackResourceRef().invoke(modelTrack);
        if (linkedModel == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final Object timelineHelper = ops.callSites(ops.resolver)
                .fileCreateSceneFromSoundsInstanceStaticField()
                .readStatic();
        if (timelineHelper == null) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, commandId);
        }
        try {
            final List<Object> soundResources = new ArrayList<>(soundFiles.size());
            for (final File soundFile : soundFiles) {
                final Object existing = ops.callSites(ops.resolver)
                        .fileResourceManagerGetResourceFor()
                        .invoke(resourceManager, soundFile);
                final Object soundResource;
                if (existing != null
                        && ops.callSites(ops.resolver)
                                .fileResourceLinkedSoundClass()
                                .isInstance(existing)) {
                    soundResource = existing;
                } else {
                    soundResource = ops.callSites(ops.resolver)
                            .newFileResourceLinkedSoundCreate()
                            .construct(soundFile);
                    if (soundResource == null) {
                        return new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId);
                    }
                    ops.callSites(ops.resolver).fileResourceGroupAdd().invoke(rootGroup, soundResource, -1);
                }
                soundResources.add(soundResource);
            }
            ops.callSites(ops.resolver)
                    .fileCreateSceneFromSoundsExecuteStatic()
                    .invokeStatic(timelineHelper, app, linkedModel, List.copyOf(soundResources));
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, commandId);
        } catch (RuntimeException failure) {
            return new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId);
        }
    }

    private Object createRenderContext(
            final Object sceneDoc,
            final int width,
            final int height,
            final boolean transparent,
            final MediaExportContractCatalog.RenderContextContract renderContextContract) {
        if (renderContextContract.hasExtraBooleanArg()) {
            return ops.callSites(ops.resolver)
                    .newFileMediaRenderCtxCreate()
                    .construct(sceneDoc, width, height, transparent, Boolean.FALSE, Boolean.FALSE);
        }
        return ops.callSites(ops.resolver)
                .newFileMediaRenderCtxCreate()
                .construct(sceneDoc, width, height, transparent, Boolean.FALSE);
    }

    private void renderAndWriteFramePng(
            final Object renderCtx, final Object frameTime, final Object imageUnpremultiply, final Path frameFile) {
        final Object writableImage =
                ops.callSites(ops.resolver).fileMediaRenderCtxRenderFrame().invoke(renderCtx, frameTime);
        if (writableImage == null) {
            throw new IllegalStateException("Rendered frame image is null");
        }
        final Object bufferedImage = ops.callSites(ops.resolver)
                .fileMediaWritableImageBufferedImage()
                .invoke(writableImage);
        if (bufferedImage == null) {
            throw new IllegalStateException("Rendered frame BufferedImage is null");
        }
        ops.callSites(ops.resolver).fileMediaImageUnpremultiplyApply().invoke(imageUnpremultiply, bufferedImage);
        ops.callSites(ops.resolver).fileMediaWritableImageWriteImage().invoke(writableImage, frameFile.toFile());
    }

    private void renderAndWriteFramePngWithQuality(
            final Object renderCtx,
            final Object frameTime,
            final Object imageUnpremultiply,
            final Path frameFile,
            final int quality) {
        final Object writableImage =
                ops.callSites(ops.resolver).fileMediaRenderCtxRenderFrame().invoke(renderCtx, frameTime);
        if (writableImage == null) {
            throw new IllegalStateException("Rendered frame image is null");
        }
        final Object bufferedImage = ops.callSites(ops.resolver)
                .fileMediaWritableImageBufferedImage()
                .invoke(writableImage);
        if (bufferedImage == null) {
            throw new IllegalStateException("Rendered frame BufferedImage is null");
        }
        ops.callSites(ops.resolver).fileMediaImageUnpremultiplyApply().invoke(imageUnpremultiply, bufferedImage);
        if (bufferedImage instanceof BufferedImage image) {
            writePngWithQuality(image, frameFile, quality);
        } else {
            ops.callSites(ops.resolver).fileMediaWritableImageWriteImage().invoke(writableImage, frameFile.toFile());
        }
    }

    /**
     * Writes an ARGB {@link BufferedImage} as lossless PNG using {@code quality} in {@code [1, 100]}
     * where {@code 100} (the default) requests maximum deflate compression (smallest output file,
     * JDK {@code PNGImageWriter} {@code compressionQuality = 0.0f}) and {@code 1} requests minimum
     * deflate compression (fastest encode, {@code compressionQuality = 1.0f}).
     */
    static void writePngWithQuality(final BufferedImage image, final Path frameFile, final int quality) {
        final Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName(PNG_FORMAT_NAME);
        if (!writers.hasNext()) {
            throw new IllegalStateException("No PNG ImageWriter available");
        }
        final ImageWriter writer = writers.next();
        try {
            final ImageWriteParam param = writer.getDefaultWriteParam();
            if (param.canWriteCompressed()) {
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                final float compressionQuality = Math.max(
                        IMAGEIO_MIN_COMPRESSION_QUALITY,
                        Math.min(
                                IMAGEIO_MAX_COMPRESSION_QUALITY,
                                (PNG_QUALITY_MAX - quality) / (float) (PNG_QUALITY_MAX - PNG_QUALITY_MIN)));
                param.setCompressionQuality(compressionQuality);
            }
            try (ImageOutputStream ios = ImageIO.createImageOutputStream(frameFile.toFile())) {
                if (ios == null) {
                    throw new IOException("Could not open PNG output stream for " + frameFile);
                }
                writer.setOutput(ios);
                writer.write(null, new IIOImage(image, null, null), param);
            }
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        } finally {
            writer.dispose();
        }
    }

    private static boolean isSameFps(final double sceneFps, final double outputFps) {
        return Math.abs(outputFps - sceneFps) < FPS_EQUALITY_EPSILON;
    }

    static int computeOutputFrameCount(final int sceneTotalFrames, final double sceneFps, final double outputFps) {
        final int clampedSceneFrames = Math.max(1, sceneTotalFrames);
        if (isSameFps(sceneFps, outputFps)) {
            return clampedSceneFrames;
        }
        final double durationSec = clampedSceneFrames / sceneFps;
        return Math.max(1, (int) Math.ceil(durationSec * outputFps - FPS_EQUALITY_EPSILON));
    }

    static int mapOutputFrameToSceneFrame(
            final int outputIndex,
            final int startFrame,
            final int endFrame,
            final double sceneFps,
            final double outputFps) {
        if (isSameFps(sceneFps, outputFps)) {
            return Math.min(endFrame, startFrame + Math.max(0, outputIndex));
        }
        final double timestampSec = Math.max(0, outputIndex) / outputFps;
        final int offset = Math.max(0, (int) Math.floor(timestampSec * sceneFps + FPS_EQUALITY_EPSILON));
        return Math.min(endFrame, startFrame + offset);
    }

    private SceneExportBounds resolveSceneExportBounds(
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
        final List<String> cmd = new ArrayList<>();
        cmd.add("ffmpeg");
        cmd.add("-y");
        cmd.add("-framerate");
        cmd.add(String.format(Locale.ROOT, DECIMAL_3_FORMAT, outputFps));
        cmd.add("-i");
        cmd.add(tempDir.resolve("frame_%06d.png").toString());

        final boolean hasAudio = audioTracks != null && !audioTracks.isEmpty();
        if (hasAudio) {
            for (VideoAudioTrackSnapshot track : audioTracks) {
                cmd.add("-i");
                cmd.add(track.sourceFile().toAbsolutePath().normalize().toString());
            }
            final int outputFrameCount = computeOutputFrameCount(sceneTotalFrames, sceneFps, outputFps);
            final double outputDurationSec = outputFrameCount / outputFps;
            final String filterGraph =
                    buildAudioFilterComplex(audioTracks, sceneFps, startFrame, sceneTotalFrames, outputDurationSec);
            if (filterGraph.length() > FILTER_COMPLEX_SCRIPT_THRESHOLD) {
                final Path scriptFile = tempDir.resolve(FILTER_COMPLEX_SCRIPT_FILE_NAME);
                try {
                    Files.createDirectories(tempDir);
                    Files.writeString(scriptFile, filterGraph, StandardCharsets.UTF_8);
                } catch (IOException ex) {
                    throw new UncheckedIOException(ex);
                }
                cmd.add("-filter_complex_script");
                cmd.add(scriptFile.toString());
            } else {
                cmd.add("-filter_complex");
                cmd.add(filterGraph);
            }
            cmd.add("-map");
            cmd.add("0:v");
            cmd.add("-map");
            cmd.add("[aout]");
        }

        final int crf = Math.max(0, Math.min(51, 51 - (options.quality() * 51) / 100));
        switch (options.format()) {
            case MP4 -> {
                cmd.add("-c:v");
                cmd.add("libx264");
                cmd.add("-pix_fmt");
                cmd.add("yuv420p");
                cmd.add("-crf");
                cmd.add(Integer.toString(crf));
                if (hasAudio) {
                    cmd.add("-c:a");
                    cmd.add("aac");
                    cmd.add("-b:a");
                    cmd.add("192k");
                }
            }
            case MOV -> {
                cmd.add("-c:v");
                cmd.add(options.transparentBackground() ? "qtrle" : "prores_ks");
                cmd.add("-pix_fmt");
                cmd.add(options.transparentBackground() ? "argb" : "yuva444p10le");
                if (hasAudio) {
                    cmd.add("-c:a");
                    cmd.add("aac");
                    cmd.add("-b:a");
                    cmd.add("192k");
                }
            }
            case WEBM -> {
                cmd.add("-c:v");
                cmd.add("libvpx-vp9");
                cmd.add("-pix_fmt");
                cmd.add(options.transparentBackground() ? "yuva420p" : "yuv420p");
                cmd.add("-crf");
                cmd.add(Integer.toString(crf));
                cmd.add("-b:v");
                cmd.add("0");
                if (hasAudio) {
                    cmd.add("-c:a");
                    cmd.add("libopus");
                    cmd.add("-b:a");
                    cmd.add("192k");
                }
            }
        }
        cmd.add(outputFile.toString());
        return cmd;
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
        final String totalDurationFormatted = formatSeconds(outputDurationSec);
        final StringBuilder graph = new StringBuilder();
        for (int i = 0; i < audioTracks.size(); i++) {
            final VideoAudioTrackSnapshot track = audioTracks.get(i);
            final int inputIdx = i + 1;
            final int offsetFrames = Math.max(0, track.internalOffsetFrames());
            final int clipFrames = Math.max(1, track.durationFrames());
            final int relStartFrames = track.startFrame() - exportStartFrame;
            final long delayMs = relStartFrames > 0 ? Math.round((relStartFrames / fps) * MILLIS_PER_SECOND) : 0L;

            graph.append('[').append(inputIdx).append(":a]");
            if (track.repeat()) {
                final double offsetSec = offsetFrames / fps;
                final double clipSec = clipFrames / fps;
                graph.append("atrim=start=")
                        .append(formatSeconds(offsetSec))
                        .append(":duration=")
                        .append(formatSeconds(clipSec))
                        .append(",asetpts=PTS-STARTPTS,aloop=loop=-1:size=")
                        .append(ALOOP_MAX_SIZE_SAMPLES);
                if (relStartFrames >= 0) {
                    final double playSec = Math.max(1, totalFrames - relStartFrames) / fps;
                    graph.append(",atrim=duration=")
                            .append(formatSeconds(playSec))
                            .append(",asetpts=PTS-STARTPTS");
                } else {
                    final int preRollFrames = Math.floorMod(-relStartFrames, clipFrames);
                    final double preRollSec = preRollFrames / fps;
                    graph.append(",atrim=start=")
                            .append(formatSeconds(preRollSec))
                            .append(":duration=")
                            .append(totalDurationFormatted)
                            .append(",asetpts=PTS-STARTPTS");
                }
            } else {
                final int preRollFrames = Math.max(0, -relStartFrames);
                final int remainingClipFrames = Math.max(1, clipFrames - preRollFrames);
                final int remainingWindowFrames = Math.max(1, totalFrames - Math.max(0, relStartFrames));
                final int playFrames = Math.min(remainingClipFrames, remainingWindowFrames);
                final double trimStartSec = (offsetFrames + preRollFrames) / fps;
                final double trimDurationSec = playFrames / fps;
                graph.append("atrim=start=")
                        .append(formatSeconds(trimStartSec))
                        .append(":duration=")
                        .append(formatSeconds(trimDurationSec))
                        .append(",asetpts=PTS-STARTPTS");
            }
            if (track.volumeEnvelope().size() >= 2) {
                graph.append(",volume=eval=frame:volume='")
                        .append(buildPiecewiseVolumeExpression(track.volumeEnvelope()))
                        .append('\'');
            } else {
                graph.append(",volume=").append(String.format(Locale.ROOT, VOLUME_DB_FORMAT, track.volumeDb()));
            }
            if (delayMs > 0L) {
                graph.append(",adelay=").append(delayMs).append(":all=1");
            }
            graph.append("[a").append(i).append("];");
        }
        if (audioTracks.size() == 1) {
            graph.append("[a0]apad=whole_dur=")
                    .append(totalDurationFormatted)
                    .append(",atrim=duration=")
                    .append(totalDurationFormatted)
                    .append(",asetpts=PTS-STARTPTS[aout]");
        } else {
            for (int i = 0; i < audioTracks.size(); i++) {
                graph.append("[a").append(i).append(']');
            }
            graph.append("amix=inputs=")
                    .append(audioTracks.size())
                    .append(":duration=longest:dropout_transition=0:normalize=0,apad=whole_dur=")
                    .append(totalDurationFormatted)
                    .append(",atrim=duration=")
                    .append(totalDurationFormatted)
                    .append(",asetpts=PTS-STARTPTS[aout]");
        }
        return graph.toString();
    }

    static String buildPiecewiseVolumeExpression(final List<VolumeEnvelopePoint> points) {
        if (points.isEmpty()) {
            return UNITY_LINEAR_GAIN_EXPRESSION;
        }
        if (points.size() == 1) {
            return "pow(10,("
                    + String.format(Locale.ROOT, DECIMAL_3_FORMAT, points.get(0).volumeDb()) + ")/"
                    + DB_AMPLITUDE_DIVISOR + ")";
        }
        final StringBuilder dbExpr = new StringBuilder();
        final int segmentCount = points.size() - 1;
        for (int i = 0; i < segmentCount; i++) {
            final VolumeEnvelopePoint p0 = points.get(i);
            final VolumeEnvelopePoint p1 = points.get(i + 1);
            dbExpr.append("if(lt(t,").append(formatSeconds(p1.timeSec())).append("),");
            final double dt = p1.timeSec() - p0.timeSec();
            final double dDb = p1.volumeDb() - p0.volumeDb();
            if (dt <= 0.0 || Math.abs(dDb) <= VOLUME_CONSTANT_EPSILON_DB) {
                dbExpr.append(String.format(Locale.ROOT, DECIMAL_3_FORMAT, p0.volumeDb()));
            } else {
                final double slope = dDb / dt;
                dbExpr.append(String.format(Locale.ROOT, DECIMAL_3_FORMAT, p0.volumeDb()));
                if (slope >= 0.0) {
                    dbExpr.append('+').append(String.format(Locale.ROOT, DECIMAL_6_FORMAT, slope));
                } else {
                    dbExpr.append(String.format(Locale.ROOT, DECIMAL_6_FORMAT, slope));
                }
                dbExpr.append("*(t-").append(formatSeconds(p0.timeSec())).append(')');
            }
            dbExpr.append(',');
        }
        dbExpr.append(String.format(
                Locale.ROOT, DECIMAL_3_FORMAT, points.get(points.size() - 1).volumeDb()));
        for (int i = 0; i < segmentCount; i++) {
            dbExpr.append(')');
        }
        return "pow(10,(" + dbExpr + ")/" + DB_AMPLITUDE_DIVISOR + ")";
    }

    private static String formatSeconds(final double seconds) {
        return String.format(Locale.ROOT, DECIMAL_6_FORMAT, Math.max(0.0, seconds));
    }

    private static String stripExtension(final String fileName) {
        final int dot = fileName.lastIndexOf('.');
        return dot > 0 ? fileName.substring(0, dot) : fileName;
    }

    private static void deleteDirectoryQuietly(final Path directory) {
        try (var stream = Files.walk(directory)) {
            stream.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // best-effort temp cleanup
                }
            });
        } catch (IOException ignored) {
            // best-effort temp cleanup
        }
    }

    private record SceneExportBounds(
            int width, int height, double sceneFps, double outputFps, int startFrame, int endFrame) {
        int sceneTotalFrames() {
            return endFrame - startFrame + 1;
        }
    }
}
