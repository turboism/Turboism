package dev.turboism.adapter.cubism.command;

import static dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.*;

import dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.VideoAudioTrackSnapshot;
import dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.VideoRenderStaging;
import dev.turboism.sdk.cubism.command.EditorAnimatedGifExportOptions;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorModelTrackTarget;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorPngSequenceExportOptions;
import dev.turboism.sdk.cubism.command.EditorVideoExportOptions;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Headless runtime operations for the typed {@link dev.turboism.sdk.cubism.command.EditorFileCommand}
 * entries. Every entry enforces {@link EditorFileUsePointGuard}, matches {@code UserFileMode},
 * validates active document state, and resolves verified native selectors before mutating or writing.
 * import static dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.*;
 *
 * /** Package-private executor for PNG sequence, animated GIF, video, and sound-scene commands. */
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
        final Object imageUnpremultiply = ops.resolver.readStaticField(MEDIA_IMAGE_UNPREMULTIPLY_INSTANCE);
        if (imageUnpremultiply == null) return unavailable(command);
        final Object renderCtx = createRenderContext(
                sceneDoc,
                bounds.width(),
                bounds.height(),
                options.transparentBackground(),
                mediaProfile.renderContext());
        if (renderCtx == null) return failed(command);
        try {
            final Object frameTime = ops.resolver.construct(MEDIA_FRAME_TIME_CREATE, bounds.startFrame());
            final String format = "%s_%0" + options.zeroPadDigits() + "d.png";
            Path firstFrame = null;
            for (int frame = bounds.startFrame(); frame <= bounds.endFrame(); frame++) {
                ops.resolver.invoke(MEDIA_FRAME_TIME_SET, frameTime, frame);
                final Path frameFile = outputDir.resolve(String.format(Locale.ROOT, format, baseName, frame));
                renderAndWriteFramePng(renderCtx, frameTime, imageUnpremultiply, frameFile);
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
        } catch (RuntimeException failure) {
            return failed(command);
        } finally {
            ops.resolver.invoke(MEDIA_RENDER_CTX_DISPOSE, renderCtx);
        }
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
        final Object appCtrlImpl = ops.resolver.readStaticField(MEDIA_APP_CTRL_INSTANCE);
        if (appCtrlImpl == null) return unavailable(command);
        try {
            final Object progressMonitor = ops.resolver.invokeStatic(MEDIA_PROGRESS_MONITOR_DEFAULT);
            if (progressMonitor == null) {
                return failed(command);
            }
            final Object canvas = ops.resolver.construct(MEDIA_CANVAS_CREATE, bounds.width(), bounds.height());
            final Object list1 = ops.resolver.construct(MEDIA_ARRAY_LIST_CREATE);
            final Object list2 = ops.resolver.construct(MEDIA_ARRAY_LIST_CREATE);
            final MediaExportContractCatalog.GifExportContract gifContract = mediaProfile.gifExport();
            final Object[] gifArgs = new Object[gifContract.parameterCount()];
            gifArgs[gifContract.appCtrlArgIndex()] = appCtrlImpl;
            gifArgs[gifContract.sceneDocArgIndex()] = sceneDoc;
            gifArgs[gifContract.startFrameArgIndex()] = bounds.startFrame();
            gifArgs[gifContract.endFrameArgIndex()] = bounds.endFrame();
            gifArgs[gifContract.canvasArgIndex()] = canvas;
            gifArgs[gifContract.widthArgIndex()] = bounds.width();
            gifArgs[gifContract.heightArgIndex()] = bounds.height();
            gifArgs[gifContract.roundedFpsArgIndex()] = (int) Math.max(1L, Math.round(bounds.fps()));
            gifArgs[gifContract.outputFileArgIndex()] = outputPath.toFile();
            gifArgs[gifContract.loopCountArgIndex()] = options.loop() ? 0 : 1;
            gifArgs[gifContract.qualityArgIndex()] = options.quality();
            for (final int falseFlagIndex : gifContract.falseFlagArgIndices()) {
                gifArgs[falseFlagIndex] = Boolean.FALSE;
            }
            gifArgs[gifContract.transparentBackgroundArgIndex()] = options.transparentBackground();
            gifArgs[gifContract.fpsArgIndex()] = bounds.fps();
            gifArgs[gifContract.progressMonitorArgIndex()] = progressMonitor;
            gifArgs[gifContract.firstListArgIndex()] = list1;
            gifArgs[gifContract.secondListArgIndex()] = list2;
            final Object rawResult = ops.resolver.invokeStatic(MEDIA_EXPORT_GIF, gifArgs);
            return Boolean.TRUE.equals(rawResult) ? executed(command) : failed(command);
        } catch (RuntimeException failure) {
            return failed(command);
        }
    }

    private static final long VIDEO_ENCODE_TIMEOUT_SECONDS = 300L;
    private static final double MIN_AUDIO_VOLUME_DB = -96.0;
    private static final double MAX_AUDIO_VOLUME_DB = 24.0;
    private static final int ALOOP_MAX_SIZE_SAMPLES = Integer.MAX_VALUE;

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
        final Object imageUnpremultiply = ops.resolver.readStaticField(MEDIA_IMAGE_UNPREMULTIPLY_INSTANCE);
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
            final Object frameTime = ops.resolver.construct(MEDIA_FRAME_TIME_CREATE, bounds.startFrame());
            int frameIndex = 0;
            for (int frame = bounds.startFrame(); frame <= bounds.endFrame(); frame++) {
                ops.resolver.invoke(MEDIA_FRAME_TIME_SET, frameTime, frame);
                final Path frameFile = tempDir.resolve(String.format(Locale.ROOT, "frame_%06d.png", frameIndex++));
                renderAndWriteFramePng(renderCtx, frameTime, imageUnpremultiply, frameFile);
            }
            staged = true;
            return new VideoRenderStaging(
                    null,
                    tempDir,
                    bounds.fps(),
                    bounds.startFrame(),
                    bounds.endFrame() - bounds.startFrame() + 1,
                    options,
                    audioTracks);
        } catch (IOException | RuntimeException failure) {
            return VideoRenderStaging.immediate(failed(command));
        } finally {
            if (renderCtx != null) {
                ops.resolver.invoke(MEDIA_RENDER_CTX_DISPOSE, renderCtx);
            }
            if (!staged && tempDir != null) {
                deleteDirectoryQuietly(tempDir);
            }
        }
    }

    private boolean hasAllAudioExportAliases() {
        return ops.hasAll(
                SCENE_ANIMATION,
                ANIMATION_CURRENT_SCENE,
                SCENE_ALL_TRACKS,
                MEDIA_SOUND_TRACK,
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
                MEDIA_ATTR_VOLUME_DOUBLE_VALUE);
    }

    /**
     * Collects active, unmuted, hierarchy-visible sound tracks overlapping {@code [bounds.startFrame(), bounds.endFrame()]}.
     * Returns {@code null} to fail closed when an active overlapping sound track references a missing or unreadable file.
     */
    private List<VideoAudioTrackSnapshot> collectActiveAudioTracksOnEdt(
            final Object sceneDoc, final SceneExportBounds bounds) {
        final Object animation = ops.sceneContext.animation(sceneDoc);
        if (animation == null) return List.of();
        final Object scene = ops.resolver.invoke(ANIMATION_CURRENT_SCENE, animation);
        if (scene == null) return List.of();
        final Object rawTracks = ops.resolver.invoke(SCENE_ALL_TRACKS, scene);
        if (!(rawTracks instanceof List<?> tracks) || tracks.isEmpty()) {
            return List.of();
        }
        final List<VideoAudioTrackSnapshot> snapshots = new ArrayList<>();
        for (Object track : tracks) {
            if (track == null) continue;
            if (!ops.resolver.isInstance(MEDIA_SOUND_TRACK, track)) continue;
            if (!Boolean.TRUE.equals(ops.resolver.invoke(MEDIA_TRACK_IS_SOUND_TRACK, track))) continue;
            if (Boolean.TRUE.equals(ops.resolver.invoke(MEDIA_TRACK_MUTE, track))) continue;
            final boolean visibleInHierarchy =
                    Boolean.TRUE.equals(ops.resolver.invoke(MEDIA_TRACK_VISIBLE_IN_HIERARCHY, track));
            final boolean soloOrVisible = Boolean.TRUE.equals(ops.resolver.invoke(MEDIA_TRACK_SOLO_OR_VISIBLE, track));
            if (!visibleInHierarchy || !soloOrVisible) continue;

            final int durationFrames = asInt(ops.resolver.invoke(MEDIA_TRACK_DURATION, track), 0);
            if (durationFrames <= 0) continue;

            final int rawStart = asInt(ops.resolver.invoke(MEDIA_TRACK_START, track), 0);
            final int trackStartFrame =
                    rawStart != 0 ? rawStart : asInt(ops.resolver.invoke(MEDIA_SOUND_TRACK_START_FRAME, track), 0);
            final int internalOffsetFrames =
                    Math.max(0, asInt(ops.resolver.invoke(MEDIA_TRACK_INTERNAL_OFFSET, track), 0));
            final boolean repeat = Boolean.TRUE.equals(ops.resolver.invoke(MEDIA_TRACK_IS_REPEAT, track));

            if (trackStartFrame > bounds.endFrame()) continue;
            if (!repeat && (long) trackStartFrame + durationFrames <= bounds.startFrame()) continue;

            final Object resourceRef = ops.resolver.invoke(MEDIA_LINKED_TRACK_RESOURCE_REF, track);
            final Object rawFile =
                    resourceRef == null ? null : ops.resolver.invoke(MEDIA_RESOURCE_REF_SRC_FILE, resourceRef);
            if (!(rawFile instanceof File srcFile)) {
                return null;
            }
            final Path normalizedFile = srcFile.toPath().toAbsolutePath().normalize();
            if (!Files.isRegularFile(normalizedFile) || !Files.isReadable(normalizedFile)) {
                return null;
            }

            final double volumeDb = resolveTrackVolumeDb(track, Math.max(bounds.startFrame(), trackStartFrame));
            snapshots.add(new VideoAudioTrackSnapshot(
                    normalizedFile, trackStartFrame, internalOffsetFrames, durationFrames, repeat, volumeDb));
        }
        return List.copyOf(snapshots);
    }

    private double resolveTrackVolumeDb(final Object track, final int evalFrame) {
        double volumeDb = 0.0;
        final Object rawDefault = ops.resolver.invoke(MEDIA_SOUND_TRACK_DEFAULT_VOLUME, track);
        if (rawDefault instanceof Number num && Double.isFinite(num.doubleValue())) {
            volumeDb += num.doubleValue();
        }
        final Object soundEffect = ops.resolver.invoke(MEDIA_TRACK_SOUND_EFFECT, track);
        if (soundEffect != null) {
            try {
                final Object attrVolume = ops.resolver.invoke(MEDIA_SOUND_EFFECT_ATTR_VOLUME, soundEffect);
                if (attrVolume != null) {
                    final Object rawAttrValue =
                            ops.resolver.invoke(MEDIA_ATTR_VOLUME_DOUBLE_VALUE, attrVolume, evalFrame);
                    if (rawAttrValue instanceof Number num && Double.isFinite(num.doubleValue())) {
                        volumeDb += num.doubleValue();
                    }
                }
            } catch (RuntimeException ignored) {
                // Fall back to default volume when the sound effect volume attribute is uninitialized.
            }
        }
        return Math.max(MIN_AUDIO_VOLUME_DB, Math.min(MAX_AUDIO_VOLUME_DB, volumeDb));
    }

    private static int asInt(final Object raw, final int fallback) {
        return raw instanceof Number num ? num.intValue() : fallback;
    }

    /** Encodes staged PNG frames and audio snapshots through ffmpeg off the UI thread with a bounded timeout. */
    EditorCommandResult encodeRenderedVideoOffEdt(
            final ResolvedEditorFileCommand command, final VideoRenderStaging staging) {
        final Path tempDir = staging.tempDir();
        try {
            final List<String> ffmpegCmd = buildVideoEncodeCommand(
                    tempDir,
                    command.file(),
                    staging.fps(),
                    staging.startFrame(),
                    staging.totalFrames(),
                    staging.options(),
                    staging.audioTracks());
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
        } finally {
            if (tempDir != null) {
                deleteDirectoryQuietly(tempDir);
            }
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
        final Object resourceManager = ops.resolver.invoke(ANIMATION_RESOURCE_MANAGER, animation);
        if (resourceManager == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final Object rootGroup = ops.resolver.invoke(RESOURCE_MANAGER_ROOT_GROUP, resourceManager);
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
        final Object linkedModel = ops.resolver.invoke(TRACK_RESOURCE_REF, modelTrack);
        if (linkedModel == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final Object timelineHelper = ops.resolver.readStaticField(CREATE_SCENE_FROM_SOUNDS_INSTANCE);
        if (timelineHelper == null) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, commandId);
        }
        try {
            final List<Object> soundResources = new ArrayList<>(soundFiles.size());
            for (final File soundFile : soundFiles) {
                final Object existing =
                        ops.resolver.invoke(RESOURCE_MANAGER_GET_RESOURCE_FOR, resourceManager, soundFile);
                final Object soundResource;
                if (existing != null && ops.resolver.isInstance(RESOURCE_LINKED_SOUND, existing)) {
                    soundResource = existing;
                } else {
                    soundResource = ops.resolver.construct(RESOURCE_LINKED_SOUND_CREATE, soundFile);
                    if (soundResource == null) {
                        return new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId);
                    }
                    ops.resolver.invoke(RESOURCE_GROUP_ADD, rootGroup, soundResource, -1);
                }
                soundResources.add(soundResource);
            }
            ops.resolver.invokeStatic(
                    CREATE_SCENE_FROM_SOUNDS_EXECUTE, timelineHelper, app, linkedModel, List.copyOf(soundResources));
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
            return ops.resolver.construct(
                    MEDIA_RENDER_CTX_CREATE, sceneDoc, width, height, transparent, Boolean.FALSE, Boolean.FALSE);
        }
        return ops.resolver.construct(MEDIA_RENDER_CTX_CREATE, sceneDoc, width, height, transparent, Boolean.FALSE);
    }

    private void renderAndWriteFramePng(
            final Object renderCtx, final Object frameTime, final Object imageUnpremultiply, final Path frameFile) {
        final Object writableImage = ops.resolver.invoke(MEDIA_RENDER_CTX_RENDER_FRAME, renderCtx, frameTime);
        if (writableImage == null) {
            throw new IllegalStateException("Rendered frame image is null");
        }
        final Object bufferedImage = ops.resolver.invoke(MEDIA_WRITABLE_IMAGE_BUFFERED_IMAGE, writableImage);
        if (bufferedImage == null) {
            throw new IllegalStateException("Rendered frame BufferedImage is null");
        }
        ops.resolver.invoke(MEDIA_IMAGE_UNPREMULTIPLY_APPLY, imageUnpremultiply, bufferedImage);
        ops.resolver.invoke(MEDIA_WRITABLE_IMAGE_WRITE_IMAGE, writableImage, frameFile.toFile());
    }

    private SceneExportBounds resolveSceneExportBounds(
            final Object sceneDoc,
            final int requestedWidth,
            final int requestedHeight,
            final double requestedFps,
            final int requestedStartFrame,
            final int requestedEndFrame) {
        final Object rawW = ops.resolver.invoke(MEDIA_SCENE_WIDTH, sceneDoc);
        final Object rawH = ops.resolver.invoke(MEDIA_SCENE_HEIGHT, sceneDoc);
        final Object movieInfo = ops.resolver.invoke(SCENE_MOVIE_INFO, sceneDoc);
        if (!(rawW instanceof Number wNum) || !(rawH instanceof Number hNum) || movieInfo == null) {
            return null;
        }
        final int width = requestedWidth > 0 ? requestedWidth : wNum.intValue();
        final int height = requestedHeight > 0 ? requestedHeight : hNum.intValue();
        if (width <= 0 || height <= 0) {
            return null;
        }
        final Object rawDuration = ops.resolver.invoke(MOVIE_INFO_DURATION, movieInfo);
        final int duration = rawDuration instanceof Number dNum ? Math.max(1, dNum.intValue()) : 1;
        final double sceneFps = ops.resolver.hasAlias(MOVIE_INFO_FPS)
                        && ops.resolver.invoke(MOVIE_INFO_FPS, movieInfo) instanceof Number fNum
                        && fNum.doubleValue() > 0.0
                ? fNum.doubleValue()
                : 30.0;
        final double fps = requestedFps > 0.0 ? requestedFps : sceneFps;
        final int startFrame = Math.max(0, requestedStartFrame);
        final int endFrame = requestedEndFrame > 0 ? requestedEndFrame : Math.max(startFrame, duration - 1);
        if (startFrame > endFrame) {
            return null;
        }
        return new SceneExportBounds(width, height, fps, startFrame, endFrame);
    }

    static List<String> buildVideoEncodeCommand(
            final Path tempDir,
            final Path outputFile,
            final double fps,
            final int startFrame,
            final int totalFrames,
            final EditorVideoExportOptions options,
            final List<VideoAudioTrackSnapshot> audioTracks) {
        final List<String> cmd = new ArrayList<>();
        cmd.add("ffmpeg");
        cmd.add("-y");
        cmd.add("-framerate");
        cmd.add(String.format(Locale.ROOT, "%.3f", fps));
        cmd.add("-i");
        cmd.add(tempDir.resolve("frame_%06d.png").toString());

        final boolean hasAudio = audioTracks != null && !audioTracks.isEmpty();
        if (hasAudio) {
            for (VideoAudioTrackSnapshot track : audioTracks) {
                cmd.add("-i");
                cmd.add(track.sourceFile().toAbsolutePath().normalize().toString());
            }
            cmd.add("-filter_complex");
            cmd.add(buildAudioFilterComplex(audioTracks, fps, startFrame, totalFrames));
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
        final double totalDurationSec = Math.max(1, totalFrames) / fps;
        final String totalDurationFormatted = formatSeconds(totalDurationSec);
        final StringBuilder graph = new StringBuilder();
        for (int i = 0; i < audioTracks.size(); i++) {
            final VideoAudioTrackSnapshot track = audioTracks.get(i);
            final int inputIdx = i + 1;
            final int offsetFrames = Math.max(0, track.internalOffsetFrames());
            final int clipFrames = Math.max(1, track.durationFrames());
            final int relStartFrames = track.startFrame() - exportStartFrame;
            final long delayMs = relStartFrames > 0 ? Math.round((relStartFrames / fps) * 1000.0) : 0L;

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
            graph.append(",volume=").append(String.format(Locale.ROOT, "%.3fdB", track.volumeDb()));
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

    private static String formatSeconds(final double seconds) {
        return String.format(Locale.ROOT, "%.6f", Math.max(0.0, seconds));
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

    private record SceneExportBounds(int width, int height, double fps, int startFrame, int endFrame) {}
}
