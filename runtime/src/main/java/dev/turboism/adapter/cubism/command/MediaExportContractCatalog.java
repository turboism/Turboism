package dev.turboism.adapter.cubism.command;

import static dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.*;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.compatibility.policy.CubismVersion;
import dev.turboism.runtime.json.RuntimeJson;
import dev.turboism.runtime.json.RuntimeJsonFields;
import dev.turboism.sdk.cubism.command.EditorAnimatedGifExportOptions;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable JSON-driven catalog of version-branched Cubism media export contracts.
 *
 * <p>Loaded once from {@code /dev/turboism/adapter/cubism/media-export-contracts.json}. Fails
 * closed to an empty catalog if the resource cannot be parsed so callers never fall back to
 * hardcoded host descriptors or version strings.</p>
 */
final class MediaExportContractCatalog {

    static final String RESOURCE_PATH = "/dev/turboism/adapter/cubism/media-export-contracts.json";
    private static final String EXPECTED_FORMAT = "turboism.media-export-contracts/v1";
    private static final int EXPECTED_SCHEMA_VERSION = 1;
    private static final MediaExportContractCatalog INSTANCE = load();

    private final List<VersionedProfile> profiles;

    private MediaExportContractCatalog(final List<VersionedProfile> profiles) {
        this.profiles = List.copyOf(profiles);
    }

    static MediaExportContractCatalog instance() {
        return INSTANCE;
    }

    Optional<MediaExportProfile> forVersion(final String cubismVersion) {
        if (cubismVersion == null || cubismVersion.isBlank()) {
            return Optional.empty();
        }
        final Optional<CubismVersion> target = parseVersion(cubismVersion);
        if (target.isEmpty()) {
            return Optional.empty();
        }
        final CubismVersion version = target.orElseThrow();
        for (final VersionedProfile entry : profiles) {
            if (entry.matches(version)) {
                return Optional.of(entry.profile());
            }
        }
        return Optional.empty();
    }

    record RenderContextContract(
            int parameterCount,
            boolean hasExtraBooleanArg,
            int sceneDocArgIndex,
            int widthArgIndex,
            int heightArgIndex,
            int physicsMotionSyncArgIndex,
            int physicsMotionSyncLocalSlot,
            int showCanvasBackgroundArgIndex,
            int showCanvasBackgroundLocalSlot,
            boolean invertTransparentBackground,
            int showWatermarkArgIndex,
            int showWatermarkLocalSlot) {

        RenderContextContract {
            if (parameterCount <= 0) {
                throw new IllegalArgumentException("renderContext parameterCount must be positive: " + parameterCount);
            }
            final boolean[] occupied = new boolean[parameterCount];
            claimRenderContextSlot(occupied, sceneDocArgIndex, "sceneDocArgIndex");
            claimRenderContextSlot(occupied, widthArgIndex, "widthArgIndex");
            claimRenderContextSlot(occupied, heightArgIndex, "heightArgIndex");
            if (hasExtraBooleanArg) {
                claimRenderContextSlot(occupied, physicsMotionSyncArgIndex, "physicsMotionSyncArgIndex");
            } else if (physicsMotionSyncArgIndex != -1) {
                throw new IllegalArgumentException(
                        "renderContext physicsMotionSyncArgIndex must be -1 when hasExtraBooleanArg is false: "
                                + physicsMotionSyncArgIndex);
            }
            claimRenderContextSlot(occupied, showCanvasBackgroundArgIndex, "showCanvasBackgroundArgIndex");
            claimRenderContextSlot(occupied, showWatermarkArgIndex, "showWatermarkArgIndex");
            for (int i = 0; i < occupied.length; i++) {
                if (!occupied[i]) {
                    throw new IllegalArgumentException("Unassigned renderContext arg index: " + i);
                }
            }
            if (hasExtraBooleanArg) {
                if (physicsMotionSyncLocalSlot < 0) {
                    throw new IllegalArgumentException("renderContext physicsMotionSyncLocalSlot must be non-negative: "
                            + physicsMotionSyncLocalSlot);
                }
            } else if (physicsMotionSyncLocalSlot != -1) {
                throw new IllegalArgumentException(
                        "renderContext physicsMotionSyncLocalSlot must be -1 when hasExtraBooleanArg is false: "
                                + physicsMotionSyncLocalSlot);
            }
            if (showCanvasBackgroundLocalSlot < 0 || showWatermarkLocalSlot < 0) {
                throw new IllegalArgumentException("renderContext local slots must be non-negative");
            }
            if (showCanvasBackgroundLocalSlot == showWatermarkLocalSlot
                    || (hasExtraBooleanArg
                            && (physicsMotionSyncLocalSlot == showCanvasBackgroundLocalSlot
                                    || physicsMotionSyncLocalSlot == showWatermarkLocalSlot))) {
                throw new IllegalArgumentException("Overlapping renderContext local slots");
            }
        }

        boolean hasPhysicsMotionSyncArg() {
            return physicsMotionSyncArgIndex >= 0;
        }

        Object[] buildArguments(
                final Object sceneDoc,
                final int width,
                final int height,
                final boolean transparentBackground,
                final boolean applyPhysicsAndMotionSync,
                final boolean showWatermark) {
            final Object[] args = new Object[parameterCount];
            args[sceneDocArgIndex] = sceneDoc;
            args[widthArgIndex] = width;
            args[heightArgIndex] = height;
            if (hasExtraBooleanArg) {
                args[physicsMotionSyncArgIndex] = applyPhysicsAndMotionSync;
            }
            args[showCanvasBackgroundArgIndex] =
                    invertTransparentBackground ? !transparentBackground : transparentBackground;
            args[showWatermarkArgIndex] = showWatermark;
            return args;
        }

        private static void claimRenderContextSlot(final boolean[] occupied, final int index, final String field) {
            if (index < 0 || index >= occupied.length) {
                throw new IllegalArgumentException("renderContext arg index out of bounds for " + field + ": " + index
                        + " (parameterCount=" + occupied.length + ")");
            }
            if (occupied[index]) {
                throw new IllegalArgumentException("Overlapping renderContext arg index for " + field + ": " + index);
            }
            occupied[index] = true;
        }
    }

    record GifExportContract(
            int parameterCount,
            boolean hasExtraBooleanArg,
            int appCtrlArgIndex,
            int sceneDocArgIndex,
            int startFrameArgIndex,
            int endFrameArgIndex,
            int canvasArgIndex,
            int widthArgIndex,
            int heightArgIndex,
            int roundedFpsArgIndex,
            int outputFileArgIndex,
            int colorCountArgIndex,
            int ditherArgIndex,
            int loopCountArgIndex,
            int supersamplingArgIndex,
            int frameOptimizationArgIndex,
            int physicsMotionSyncArgIndex,
            int transparentBackgroundArgIndex,
            int transparentBackgroundLocalSlot,
            int fpsArgIndex,
            int progressMonitorArgIndex,
            int progressMonitorLocalSlot,
            int firstListArgIndex,
            int secondListArgIndex) {

        GifExportContract {
            if (parameterCount <= 0) {
                throw new IllegalArgumentException("parameterCount must be positive: " + parameterCount);
            }
            final boolean[] occupied = new boolean[parameterCount];
            claimSlot(occupied, appCtrlArgIndex, "appCtrlArgIndex");
            claimSlot(occupied, sceneDocArgIndex, "sceneDocArgIndex");
            claimSlot(occupied, startFrameArgIndex, "startFrameArgIndex");
            claimSlot(occupied, endFrameArgIndex, "endFrameArgIndex");
            claimSlot(occupied, canvasArgIndex, "canvasArgIndex");
            claimSlot(occupied, widthArgIndex, "widthArgIndex");
            claimSlot(occupied, heightArgIndex, "heightArgIndex");
            claimSlot(occupied, roundedFpsArgIndex, "roundedFpsArgIndex");
            claimSlot(occupied, outputFileArgIndex, "outputFileArgIndex");
            claimSlot(occupied, colorCountArgIndex, "colorCountArgIndex");
            claimSlot(occupied, ditherArgIndex, "ditherArgIndex");
            claimSlot(occupied, loopCountArgIndex, "loopCountArgIndex");
            claimSlot(occupied, supersamplingArgIndex, "supersamplingArgIndex");
            claimSlot(occupied, frameOptimizationArgIndex, "frameOptimizationArgIndex");
            if (hasExtraBooleanArg) {
                claimSlot(occupied, physicsMotionSyncArgIndex, "physicsMotionSyncArgIndex");
            } else if (physicsMotionSyncArgIndex != -1) {
                throw new IllegalArgumentException("physicsMotionSyncArgIndex must be -1 when hasExtraBooleanArg is"
                        + " false: " + physicsMotionSyncArgIndex);
            }
            claimSlot(occupied, transparentBackgroundArgIndex, "transparentBackgroundArgIndex");
            claimSlot(occupied, fpsArgIndex, "fpsArgIndex");
            claimSlot(occupied, progressMonitorArgIndex, "progressMonitorArgIndex");
            claimSlot(occupied, firstListArgIndex, "firstListArgIndex");
            claimSlot(occupied, secondListArgIndex, "secondListArgIndex");
            for (int i = 0; i < occupied.length; i++) {
                if (!occupied[i]) {
                    throw new IllegalArgumentException("Unassigned GIF arg index: " + i);
                }
            }
            if (transparentBackgroundLocalSlot < 0 || progressMonitorLocalSlot < 0) {
                throw new IllegalArgumentException("Local slots must be non-negative");
            }
            if (transparentBackgroundLocalSlot == progressMonitorLocalSlot) {
                throw new IllegalArgumentException("Overlapping GIF local slots: " + transparentBackgroundLocalSlot);
            }
        }

        boolean hasPhysicsMotionSyncArg() {
            return physicsMotionSyncArgIndex >= 0;
        }

        Object[] buildArguments(
                final Object appCtrlImpl,
                final Object sceneDoc,
                final int startFrame,
                final int endFrame,
                final Object canvas,
                final int width,
                final int height,
                final double outputFps,
                final File outputFile,
                final EditorAnimatedGifExportOptions options,
                final Object progressMonitor,
                final Object firstList,
                final Object secondList) {
            final Object[] gifArgs = new Object[parameterCount];
            gifArgs[appCtrlArgIndex] = appCtrlImpl;
            gifArgs[sceneDocArgIndex] = sceneDoc;
            gifArgs[startFrameArgIndex] = startFrame;
            gifArgs[endFrameArgIndex] = endFrame;
            gifArgs[canvasArgIndex] = canvas;
            gifArgs[widthArgIndex] = width;
            gifArgs[heightArgIndex] = height;
            gifArgs[roundedFpsArgIndex] = (int) Math.max(1L, Math.round(outputFps));
            gifArgs[outputFileArgIndex] = outputFile;
            gifArgs[colorCountArgIndex] = options.colorCount();
            gifArgs[ditherArgIndex] = options.dither();
            gifArgs[loopCountArgIndex] = options.loop() ? 0 : 1;
            gifArgs[supersamplingArgIndex] = options.supersampling();
            gifArgs[frameOptimizationArgIndex] = options.frameOptimization();
            if (hasExtraBooleanArg) {
                gifArgs[physicsMotionSyncArgIndex] = options.applyPhysicsAndMotionSync();
            }
            gifArgs[transparentBackgroundArgIndex] = options.transparentBackground();
            gifArgs[fpsArgIndex] = outputFps;
            gifArgs[progressMonitorArgIndex] = progressMonitor;
            gifArgs[firstListArgIndex] = firstList;
            gifArgs[secondListArgIndex] = secondList;
            return gifArgs;
        }

        private static void claimSlot(final boolean[] occupied, final int index, final String field) {
            if (index < 0 || index >= occupied.length) {
                throw new IllegalArgumentException("GIF arg index out of bounds for " + field + ": " + index
                        + " (parameterCount=" + occupied.length + ")");
            }
            if (occupied[index]) {
                throw new IllegalArgumentException("Overlapping GIF arg index for " + field + ": " + index);
            }
            occupied[index] = true;
        }
    }

    record MediaExportProfile(RenderContextContract renderContext, GifExportContract gifExport) {
        MediaExportProfile {
            Objects.requireNonNull(renderContext, "renderContext");
            Objects.requireNonNull(gifExport, "gifExport");
        }
    }

    private record VersionedProfile(CubismVersion minVersion, CubismVersion maxVersion, MediaExportProfile profile) {
        boolean matches(final CubismVersion version) {
            return version.compareTo(minVersion) >= 0 && version.compareTo(maxVersion) <= 0;
        }

        boolean overlaps(final VersionedProfile other) {
            return minVersion.compareTo(other.maxVersion) <= 0 && other.minVersion.compareTo(maxVersion) <= 0;
        }
    }

    private static MediaExportContractCatalog load() {
        try (InputStream stream = MediaExportContractCatalog.class.getResourceAsStream(RESOURCE_PATH)) {
            if (stream == null) {
                return new MediaExportContractCatalog(List.of());
            }
            return parse(stream);
        } catch (IOException failure) {
            return new MediaExportContractCatalog(List.of());
        }
    }

    static MediaExportContractCatalog parse(final InputStream stream) {
        try {
            final JsonNode root = RuntimeJson.strict().readTree(stream);
            if (!EXPECTED_FORMAT.equals(root.path("format").asText(""))
                    || root.path("schemaVersion").asInt(-1) != EXPECTED_SCHEMA_VERSION) {
                return new MediaExportContractCatalog(List.of());
            }
            final JsonNode profilesNode = root.path("profiles");
            if (!profilesNode.isArray() || profilesNode.isEmpty()) {
                return new MediaExportContractCatalog(List.of());
            }
            final List<VersionedProfile> parsed = new ArrayList<>();
            for (final JsonNode node : profilesNode) {
                final String range = node.path("versions").asText("");
                final int sep = range.indexOf("..");
                if (sep <= 0 || sep + 2 >= range.length()) {
                    return new MediaExportContractCatalog(List.of());
                }
                final Optional<CubismVersion> minVersion = parseVersion(range.substring(0, sep));
                final Optional<CubismVersion> maxVersion = parseVersion(range.substring(sep + 2));
                if (minVersion.isEmpty()
                        || maxVersion.isEmpty()
                        || minVersion.orElseThrow().compareTo(maxVersion.orElseThrow()) > 0) {
                    return new MediaExportContractCatalog(List.of());
                }
                final JsonNode renderCtx = node.path("renderContext");
                final JsonNode gifExport = node.path("gifExport");
                if (!renderCtx.isObject() || !gifExport.isObject()) {
                    return new MediaExportContractCatalog(List.of());
                }
                final boolean renderHasExtraBooleanArg = requireBoolean(renderCtx, "hasExtraBooleanArg");
                final int renderPhysicsArgIndex = renderHasExtraBooleanArg || renderCtx.has("physicsMotionSyncArgIndex")
                        ? requireInt(renderCtx, "physicsMotionSyncArgIndex")
                        : -1;
                final int renderPhysicsLocalSlot =
                        renderHasExtraBooleanArg || renderCtx.has("physicsMotionSyncLocalSlot")
                                ? requireInt(renderCtx, "physicsMotionSyncLocalSlot")
                                : -1;
                final RenderContextContract renderContextContract = new RenderContextContract(
                        requireInt(renderCtx, "parameterCount"),
                        renderHasExtraBooleanArg,
                        requireInt(renderCtx, "sceneDocArgIndex"),
                        requireInt(renderCtx, "widthArgIndex"),
                        requireInt(renderCtx, "heightArgIndex"),
                        renderPhysicsArgIndex,
                        renderPhysicsLocalSlot,
                        requireInt(renderCtx, "showCanvasBackgroundArgIndex"),
                        requireInt(renderCtx, "showCanvasBackgroundLocalSlot"),
                        requireBoolean(renderCtx, "invertTransparentBackground"),
                        requireInt(renderCtx, "showWatermarkArgIndex"),
                        requireInt(renderCtx, "showWatermarkLocalSlot"));
                final boolean hasExtraBooleanArg = requireBoolean(gifExport, "hasExtraBooleanArg");
                final int physicsMotionSyncArgIndex = hasExtraBooleanArg || gifExport.has("physicsMotionSyncArgIndex")
                        ? requireInt(gifExport, "physicsMotionSyncArgIndex")
                        : -1;
                final GifExportContract gifExportContract = new GifExportContract(
                        requireInt(gifExport, "parameterCount"),
                        hasExtraBooleanArg,
                        requireInt(gifExport, "appCtrlArgIndex"),
                        requireInt(gifExport, "sceneDocArgIndex"),
                        requireInt(gifExport, "startFrameArgIndex"),
                        requireInt(gifExport, "endFrameArgIndex"),
                        requireInt(gifExport, "canvasArgIndex"),
                        requireInt(gifExport, "widthArgIndex"),
                        requireInt(gifExport, "heightArgIndex"),
                        requireInt(gifExport, "roundedFpsArgIndex"),
                        requireInt(gifExport, "outputFileArgIndex"),
                        requireInt(gifExport, "colorCountArgIndex"),
                        requireInt(gifExport, "ditherArgIndex"),
                        requireInt(gifExport, "loopCountArgIndex"),
                        requireInt(gifExport, "supersamplingArgIndex"),
                        requireInt(gifExport, "frameOptimizationArgIndex"),
                        physicsMotionSyncArgIndex,
                        requireInt(gifExport, "transparentBackgroundArgIndex"),
                        requireInt(gifExport, "transparentBackgroundLocalSlot"),
                        requireInt(gifExport, "fpsArgIndex"),
                        requireInt(gifExport, "progressMonitorArgIndex"),
                        requireInt(gifExport, "progressMonitorLocalSlot"),
                        requireInt(gifExport, "firstListArgIndex"),
                        requireInt(gifExport, "secondListArgIndex"));
                final VersionedProfile candidate = new VersionedProfile(
                        minVersion.orElseThrow(),
                        maxVersion.orElseThrow(),
                        new MediaExportProfile(renderContextContract, gifExportContract));
                for (final VersionedProfile existing : parsed) {
                    if (existing.overlaps(candidate)) {
                        return new MediaExportContractCatalog(List.of());
                    }
                }
                parsed.add(candidate);
            }
            return new MediaExportContractCatalog(parsed);
        } catch (IOException | IllegalArgumentException failure) {
            return new MediaExportContractCatalog(List.of());
        }
    }

    private static boolean requireBoolean(final JsonNode node, final String field) {
        return RuntimeJsonFields.requireBoolean(
                node, field, ignored -> new IllegalArgumentException("Missing boolean field: " + field));
    }

    private static int requireInt(final JsonNode node, final String field) {
        return RuntimeJsonFields.requireInt(
                node, field, ignored -> new IllegalArgumentException("Missing int field: " + field));
    }

    static final String[] MEDIA_RENDER_ALIASES = {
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
        MEDIA_WRITABLE_IMAGE_WRITE_IMAGE
    };

    static final String[] GIF_EXPORT_ALIASES = {
        SCENE_MOVIE_INFO,
        MOVIE_INFO_FPS,
        MOVIE_INFO_DURATION,
        MEDIA_APP_CTRL_INSTANCE,
        MEDIA_SCENE_WIDTH,
        MEDIA_SCENE_HEIGHT,
        MEDIA_CANVAS_CREATE,
        MEDIA_ARRAY_LIST_CREATE,
        MEDIA_PROGRESS_MONITOR_DEFAULT,
        MEDIA_EXPORT_GIF
    };

    static final String[] AUDIO_EXPORT_ALIASES = {
        SCENE_ANIMATION,
        ANIMATION_CURRENT_SCENE,
        SCENE_ALL_SOUND_TRACKS,
        MEDIA_SOUND_TRACK,
        MEDIA_SOUND_TRACK_ENTRY_TRACK,
        MEDIA_SOUND_TRACK_ENTRY_PARENT_SCENE_TRACK,
        MEDIA_SOUND_TRACK_ENTRY_EFFECTIVE_START_FRAME,
        MEDIA_SOUND_TRACK_ENTRY_CLIPPED_START_FRAME,
        MEDIA_SOUND_TRACK_ENTRY_CLIPPED_END_FRAME,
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
        MEDIA_ATTR_VOLUME_KEY_FRAMES
    };

    private static Optional<CubismVersion> parseVersion(final String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        return CubismVersion.tryParse(raw.trim());
    }
}
