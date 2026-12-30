package dev.turboism.plugin.mcp.domain.animation;

import static dev.turboism.plugin.mcp.domain.animation.McpAnimationExportDomain.*;

import dev.turboism.plugin.ioutils.PluginSha256;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpWriteResults;
import dev.turboism.sdk.cubism.command.EditorAnimatedGifExportOptions;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorFileCommandOptions;
import dev.turboism.sdk.cubism.command.EditorPngSequenceExportOptions;
import dev.turboism.sdk.cubism.command.EditorVideoExportOptions;
import dev.turboism.sdk.cubism.command.export.EditorSceneExportScope;
import dev.turboism.sdk.cubism.export.RuntimeAnimationAsset;
import dev.turboism.sdk.cubism.export.RuntimeAnimationAssetKind;
import dev.turboism.sdk.cubism.export.RuntimeAnimationExportSettings;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.json.Json;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

final class McpAnimationExportSupport {
    private McpAnimationExportSupport() {}

    static Archive buildArchive(final List<RuntimeAnimationAsset> assets, final Plan plan) throws IOException {
        final BoundedOutput out = new BoundedOutput(plan.maxArchiveBytes());
        final List<Map<String, Object>> entries = new ArrayList<>();
        try (ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            for (RuntimeAnimationAsset asset : assets) {
                final byte[] bytes = asset.jsonContent().getBytes(StandardCharsets.UTF_8);
                writeZipEntry(zip, asset.fileName(), bytes);
                entries.add(Map.of(
                        "path",
                        asset.fileName(),
                        "kind",
                        asset.kind().name(),
                        "mimeType",
                        MIME_JSON,
                        "byteLength",
                        bytes.length,
                        "sha256",
                        sha256(bytes)));
            }
            final Map<String, Object> manifest = new LinkedHashMap<>();
            manifest.put("schemaVersion", 1);
            manifest.put("format", "cubism-runtime-animation-package");
            manifest.put("sourceHash", plan.sourceHash());
            manifest.put("sceneGuid", plan.sceneGuid());
            manifest.put("baseName", plan.settings().baseName());
            manifest.put("entries", List.copyOf(entries));
            final byte[] manifestBytes = Json.stringify(manifest).getBytes(StandardCharsets.UTF_8);
            writeZipEntry(zip, PATH_MANIFEST, manifestBytes);
            zip.finish();
            final byte[] archiveBytes = out.toByteArray();
            return new Archive(archiveBytes, manifest, sha256(archiveBytes));
        }
    }

    static void writeZipEntry(final ZipOutputStream zip, final String path, final byte[] bytes) throws IOException {
        final ZipEntry entry = new ZipEntry(path);
        entry.setTime(0L);
        zip.putNextEntry(entry);
        zip.write(bytes);
        zip.closeEntry();
    }

    static AnimationScene resolveScene(final AnimationDocument document, final String sceneGuid) {
        final List<AnimationScene> scenes = document.scenes();
        if (sceneGuid != null) {
            for (AnimationScene scene : scenes) {
                if (sceneGuid.equals(scene.guid())) {
                    return scene;
                }
            }
            throw new NoSuchElementException("Animation scene not found: " + sceneGuid);
        }
        for (AnimationScene scene : scenes) {
            if (scene.current()) {
                return scene;
            }
        }
        if (!scenes.isEmpty()) {
            return scenes.get(0);
        }
        throw new NoSuchElementException("Animation document has no scenes");
    }

    static Map<String, Object> summarizeSource(final AnimationDocument document, final AnimationScene scene) {
        int trackCount = 0;
        int keyframeCount = 0;
        final List<AnimationTrack> queue = new ArrayList<>(scene.tracks());
        for (int i = 0; i < queue.size(); i++) {
            final AnimationTrack track = queue.get(i);
            trackCount++;
            for (AnimationAttribute attr : track.attributes()) {
                keyframeCount += attr.keyframes().size();
            }
            queue.addAll(track.children());
        }
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("animationName", document.animationName());
        out.put("sceneGuid", scene.guid());
        out.put("sceneName", scene.name());
        out.put("startFrame", scene.startFrame());
        out.put("durationFrames", scene.durationFrames());
        out.put("framesPerSecond", scene.framesPerSecond());
        out.put("loopMotion", scene.loopMotion());
        out.put("markerCount", scene.markers().size());
        out.put("trackCount", trackCount);
        out.put("keyframeCount", keyframeCount);
        return out;
    }

    static void verifySource(
            final AnimationDocument document, final AnimationScene scene, final Map<String, Object> expected) {
        if (!expected.equals(summarizeSource(document, scene))) {
            throw new McpDomainSupport.Stale();
        }
    }

    static RuntimeAnimationExportSettings parseSettings(final Object raw) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("settings must be an object");
        }
        final String baseName = McpDomainSupport.text(map.get("baseName"), 128);
        if (!(map.get("kinds") instanceof List<?> rawKinds) || rawKinds.isEmpty()) {
            throw new IllegalArgumentException("settings.kinds must be a non-empty array");
        }
        final Set<RuntimeAnimationAssetKind> kinds = EnumSet.noneOf(RuntimeAnimationAssetKind.class);
        for (Object item : rawKinds) {
            if (!(item instanceof String text)) {
                throw new IllegalArgumentException("settings.kinds entry must be a string");
            }
            kinds.add(RuntimeAnimationAssetKind.valueOf(text));
        }
        final double fadeInTime = map.get("fadeInTime") instanceof Number n ? n.doubleValue() : 0.5;
        final double fadeOutTime = map.get("fadeOutTime") instanceof Number n ? n.doubleValue() : 0.5;
        final boolean areBeziersRestricted = !Boolean.FALSE.equals(map.get("areBeziersRestricted"));
        final Map<String, Double> parameterFadeInTimes = parseFadeTimeMap(map.get("parameterFadeInTimes"));
        final Map<String, Double> parameterFadeOutTimes = parseFadeTimeMap(map.get("parameterFadeOutTimes"));
        final List<RuntimeAnimationExportSettings.MotionUserDataEvent> motionUserData = new ArrayList<>();
        if (map.get("motionUserData") instanceof List<?> rawMotionUserData) {
            for (Object item : rawMotionUserData) {
                if (!(item instanceof Map<?, ?> row)) {
                    throw new IllegalArgumentException("motionUserData entry must be an object");
                }
                final Object value = row.get("value");
                if (!(value instanceof String text)) {
                    throw new IllegalArgumentException("motionUserData.value must be a string");
                }
                motionUserData.add(
                        new RuntimeAnimationExportSettings.MotionUserDataEvent(requireNumber(row.get("time")), text));
            }
        }
        final List<RuntimeAnimationExportSettings.ExpressionParameter> expParams = new ArrayList<>();
        if (map.get("expressionParameters") instanceof List<?> rawExp) {
            for (Object item : rawExp) {
                if (!(item instanceof Map<?, ?> row)) {
                    throw new IllegalArgumentException("expressionParameters entry must be an object");
                }
                expParams.add(new RuntimeAnimationExportSettings.ExpressionParameter(
                        McpDomainSupport.text(row.get("id"), 256),
                        requireNumber(row.get("value")),
                        McpDomainSupport.text(row.get("blend"), 32)));
            }
        }
        final List<List<RuntimeAnimationExportSettings.PosePart>> poseGroups = new ArrayList<>();
        if (map.get("poseGroups") instanceof List<?> rawGroups) {
            for (Object groupItem : rawGroups) {
                if (!(groupItem instanceof List<?> rawParts)) {
                    throw new IllegalArgumentException("poseGroups entry must be an array");
                }
                final List<RuntimeAnimationExportSettings.PosePart> parts = new ArrayList<>();
                for (Object partItem : rawParts) {
                    if (!(partItem instanceof Map<?, ?> row)) {
                        throw new IllegalArgumentException("pose part must be an object");
                    }
                    final List<String> links = new ArrayList<>();
                    if (row.get("link") instanceof List<?> rawLinks) {
                        for (Object link : rawLinks) {
                            links.add(McpDomainSupport.text(link, 256));
                        }
                    }
                    parts.add(new RuntimeAnimationExportSettings.PosePart(
                            McpDomainSupport.text(row.get("id"), 256), links));
                }
                poseGroups.add(parts);
            }
        }
        final List<RuntimeAnimationExportSettings.UserDataEntry> userData = new ArrayList<>();
        if (map.get("userData") instanceof List<?> rawUserData) {
            for (Object item : rawUserData) {
                if (!(item instanceof Map<?, ?> row)) {
                    throw new IllegalArgumentException("userData entry must be an object");
                }
                final Object value = row.get("value");
                if (!(value instanceof String text)) {
                    throw new IllegalArgumentException("userData.value must be a string");
                }
                userData.add(new RuntimeAnimationExportSettings.UserDataEntry(
                        McpDomainSupport.text(row.get("target"), 128),
                        McpDomainSupport.text(row.get("id"), 256),
                        text));
            }
        }
        return new RuntimeAnimationExportSettings(
                baseName,
                kinds,
                fadeInTime,
                fadeOutTime,
                expParams,
                poseGroups,
                userData,
                areBeziersRestricted,
                parameterFadeInTimes,
                parameterFadeOutTimes,
                motionUserData);
    }

    static Map<String, Double> parseFadeTimeMap(final Object raw) {
        if (raw == null) {
            return Map.of();
        }
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("parameter fade time map must be an object");
        }
        final Map<String, Double> out = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            out.put(McpDomainSupport.text(entry.getKey(), 256), requireNumber(entry.getValue()));
        }
        return out;
    }

    static Map<String, Object> projectSettings(final RuntimeAnimationExportSettings settings) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("baseName", settings.baseName());
        out.put("kinds", settings.kinds().stream().map(Enum::name).sorted().toList());
        out.put("fadeInTime", settings.fadeInTime());
        out.put("fadeOutTime", settings.fadeOutTime());
        out.put("areBeziersRestricted", settings.areBeziersRestricted());
        return out;
    }

    static int parseMaxArchiveBytes(final Object raw) {
        if (!(raw instanceof Map<?, ?> map) || !(map.get("maxArchiveBytes") instanceof Number number)) {
            throw new IllegalArgumentException("budgets.maxArchiveBytes is required");
        }
        final int value = number.intValue();
        if (value < 256 || value > McpAnimationExportSchemas.MAX_ARCHIVE_BYTES) {
            throw new IllegalArgumentException("budgets.maxArchiveBytes out of range");
        }
        return value;
    }

    static double requireNumber(final Object raw) {
        if (!(raw instanceof Number number) || !Double.isFinite(number.doubleValue())) {
            throw new IllegalArgumentException("Expected finite number");
        }
        return number.doubleValue();
    }

    static String sha256(final byte[] bytes) {
        return PluginSha256.hex(bytes);
    }

    static EditorFileCommand mediaCommandFor(final String mediaKind) {
        return switch (mediaKind) {
            case "VIDEO" -> EditorFileCommand.EXPORT_VIDEO;
            case "ANIMATED_GIF" -> EditorFileCommand.EXPORT_ANIMATED_GIF;
            case "PNG_SEQUENCE" -> EditorFileCommand.EXPORT_PNG_SEQUENCE;
            default -> throw new IllegalArgumentException("Unsupported mediaKind: " + mediaKind);
        };
    }

    static Set<String> mediaExtensionsFor(final String mediaKind) {
        return switch (mediaKind) {
            case "VIDEO" -> VIDEO_EXTENSIONS;
            case "ANIMATED_GIF" -> GIF_EXTENSIONS;
            case "PNG_SEQUENCE" -> PNG_EXTENSIONS;
            default -> throw new IllegalArgumentException("Unsupported mediaKind: " + mediaKind);
        };
    }

    record ParsedMediaOptions(
            EditorFileCommandOptions options, Map<String, Object> exactLoopInfo, Map<String, Object> errorResponse) {}

    static final double EXACT_LOOP_EPSILON = 1e-6;
    static final double[] STANDARD_EXPORT_FPS = {60.0, 30.0, 24.0, 20.0, 15.0, 12.0, 10.0, 6.0, 5.0};

    static ParsedMediaOptions parseMediaOptions(final String mediaKind, final Object raw, final AnimationScene scene) {
        final Map<?, ?> map = raw instanceof Map<?, ?> m ? m : Map.of();
        final boolean exactLoop = boolOpt(map, "exactLoop", false);
        Integer startFrameOverride = null;
        Integer endFrameOverride = null;
        Map<String, Object> exactLoopInfo = null;
        if (exactLoop) {
            final int loopStart = map.get("loopStartFrame") instanceof Number n
                    ? n.intValue()
                    : (map.get("startFrame") instanceof Number n ? n.intValue() : scene.startFrame());
            final int loopEnd = map.get("loopEndFrame") instanceof Number n
                    ? n.intValue()
                    : (map.get("endFrame") instanceof Number n
                            ? n.intValue()
                            : scene.startFrame() + scene.durationFrames());
            if (loopStart < 0 || loopEnd <= loopStart || loopEnd - 1 <= 0) {
                throw new IllegalArgumentException(
                        "exactLoop requires 0 <= loopStartFrame < loopEndFrame and loopEndFrame >= 2");
            }
            final double sceneFps = scene.framesPerSecond();
            if (!Double.isFinite(sceneFps) || sceneFps <= 0.0) {
                throw new IllegalArgumentException("Scene framesPerSecond must be finite and positive for exactLoop");
            }
            final double requestedFps = doubleOpt(map, "fps", 0.0);
            if (!Double.isFinite(requestedFps) || requestedFps < 0.0) {
                throw new IllegalArgumentException("fps must be finite and >= 0");
            }
            final double exportFps = requestedFps > 0.0 ? requestedFps : sceneFps;
            final int periodFrames = loopEnd - loopStart;
            final double exactExportFrames = periodFrames * exportFps / sceneFps;
            final double roundedExportFrames = Math.rint(exactExportFrames);
            if (Math.abs(exactExportFrames - roundedExportFrames) > EXACT_LOOP_EPSILON || roundedExportFrames < 1.0) {
                final Map<String, Object> details = new LinkedHashMap<>();
                details.put("mediaKind", mediaKind);
                details.put("loopStartFrame", loopStart);
                details.put("loopEndFrame", loopEnd);
                details.put("sceneFps", sceneFps);
                details.put("exportFps", exportFps);
                details.put("computedFrameCount", exactExportFrames);
                details.put("recommendedFps", computeRecommendedLoopFps(periodFrames, sceneFps));
                return new ParsedMediaOptions(
                        null,
                        null,
                        McpWriteResults.envelope(Map.of("ok", false, "error", "INEXACT_LOOP", "details", details)));
            }
            startFrameOverride = loopStart;
            endFrameOverride = loopEnd - 1;
            exactLoopInfo = new LinkedHashMap<>();
            exactLoopInfo.put("enabled", true);
            exactLoopInfo.put("loopStartFrame", loopStart);
            exactLoopInfo.put("loopEndFrame", loopEnd);
            exactLoopInfo.put("exportStartFrame", startFrameOverride);
            exactLoopInfo.put("exportEndFrame", endFrameOverride);
            exactLoopInfo.put("sceneFps", sceneFps);
            exactLoopInfo.put("exportFps", exportFps);
            exactLoopInfo.put("exportFrameCount", (int) roundedExportFrames);
        }
        final EditorFileCommandOptions options =
                switch (mediaKind) {
                    case "VIDEO" -> {
                        final var d = EditorVideoExportOptions.defaults();
                        final var format = map.get("format") instanceof String s
                                ? EditorVideoExportOptions.VideoFormat.valueOf(s)
                                : d.format();
                        yield new EditorVideoExportOptions(
                                intOpt(map, "width", d.width()),
                                intOpt(map, "height", d.height()),
                                doubleOpt(map, "fps", d.fps()),
                                startFrameOverride != null
                                        ? startFrameOverride
                                        : intOpt(map, "startFrame", d.startFrame()),
                                endFrameOverride != null ? endFrameOverride : intOpt(map, "endFrame", d.endFrame()),
                                boolOpt(map, "transparentBackground", d.transparentBackground()),
                                intOpt(map, "quality", d.quality()),
                                boolOpt(map, "includeAudio", d.includeAudio()),
                                format,
                                parseSceneScope(map.get("sceneScope"), d.sceneScope()),
                                boolOpt(map, "applyPhysicsAndMotionSync", d.applyPhysicsAndMotionSync()));
                    }
                    case "ANIMATED_GIF" -> {
                        final var d = EditorAnimatedGifExportOptions.defaults();
                        final int quality = intOpt(map, "quality", d.quality());
                        final int colorCount = map.get("colorCount") instanceof Number n
                                ? n.intValue()
                                : (map.containsKey("quality")
                                        ? new EditorAnimatedGifExportOptions(0, 0, 0.0, 0, 0, false, true, quality)
                                                .colorCount()
                                        : d.colorCount());
                        yield new EditorAnimatedGifExportOptions(
                                intOpt(map, "width", d.width()),
                                intOpt(map, "height", d.height()),
                                doubleOpt(map, "fps", d.fps()),
                                startFrameOverride != null
                                        ? startFrameOverride
                                        : intOpt(map, "startFrame", d.startFrame()),
                                endFrameOverride != null ? endFrameOverride : intOpt(map, "endFrame", d.endFrame()),
                                boolOpt(map, "transparentBackground", d.transparentBackground()),
                                boolOpt(map, "loop", d.loop()),
                                quality,
                                colorCount,
                                boolOpt(map, "dither", d.dither()),
                                boolOpt(map, "supersampling", d.supersampling()),
                                boolOpt(map, "frameOptimization", d.frameOptimization()),
                                boolOpt(map, "applyPhysicsAndMotionSync", d.applyPhysicsAndMotionSync()),
                                parseSceneScope(map.get("sceneScope"), d.sceneScope()));
                    }
                    case "PNG_SEQUENCE" -> {
                        final var d = EditorPngSequenceExportOptions.defaults();
                        yield new EditorPngSequenceExportOptions(
                                intOpt(map, "width", d.width()),
                                intOpt(map, "height", d.height()),
                                doubleOpt(map, "fps", d.fps()),
                                startFrameOverride != null
                                        ? startFrameOverride
                                        : intOpt(map, "startFrame", d.startFrame()),
                                endFrameOverride != null ? endFrameOverride : intOpt(map, "endFrame", d.endFrame()),
                                boolOpt(map, "transparentBackground", d.transparentBackground()),
                                intOpt(map, "quality", d.quality()),
                                intOpt(map, "zeroPadDigits", d.zeroPadDigits()),
                                parseSceneScope(map.get("sceneScope"), d.sceneScope()),
                                boolOpt(map, "applyPhysicsAndMotionSync", d.applyPhysicsAndMotionSync()));
                    }
                    default -> throw new IllegalArgumentException("Unsupported mediaKind: " + mediaKind);
                };
        return new ParsedMediaOptions(options, exactLoopInfo, null);
    }

    static List<Double> computeRecommendedLoopFps(final int periodFrames, final double sceneFps) {
        final List<Double> candidates = new ArrayList<>();
        candidates.add(sceneFps);
        for (final double fps : STANDARD_EXPORT_FPS) {
            if (Math.abs(fps - sceneFps) <= EXACT_LOOP_EPSILON) {
                continue;
            }
            final double frames = periodFrames * fps / sceneFps;
            if (frames >= 1.0 && Math.abs(frames - Math.rint(frames)) <= EXACT_LOOP_EPSILON) {
                candidates.add(fps);
            }
        }
        return List.copyOf(candidates);
    }

    static EditorSceneExportScope parseSceneScope(final Object raw, final EditorSceneExportScope defaultScope) {
        if (raw == null) {
            return defaultScope;
        }
        if (raw instanceof String modeText) {
            final var mode = EditorSceneExportScope.SelectionMode.valueOf(modeText);
            return switch (mode) {
                case ACTIVE_SCENE -> EditorSceneExportScope.activeScene();
                case EXPORT_FLAGGED_SCENES -> EditorSceneExportScope.exportFlaggedScenes();
                case EXPLICIT_SCENES ->
                    throw new IllegalArgumentException(
                            "sceneScope EXPLICIT_SCENES requires an object with non-empty sceneIdentifiers");
            };
        }
        if (raw instanceof Map<?, ?> map) {
            final Object rawMode = map.get("mode");
            if (!(rawMode instanceof String modeText)) {
                throw new IllegalArgumentException("sceneScope.mode must be a string");
            }
            final var mode = EditorSceneExportScope.SelectionMode.valueOf(modeText);
            List<String> identifiers = List.of();
            if (map.get("sceneIdentifiers") != null) {
                if (!(map.get("sceneIdentifiers") instanceof List<?> list)) {
                    throw new IllegalArgumentException("sceneScope.sceneIdentifiers must be a list of strings");
                }
                final List<String> parsed = new ArrayList<>(list.size());
                for (Object item : list) {
                    if (!(item instanceof String text)) {
                        throw new IllegalArgumentException("sceneScope.sceneIdentifiers entries must be strings");
                    }
                    parsed.add(text);
                }
                identifiers = List.copyOf(parsed);
            }
            return new EditorSceneExportScope(mode, identifiers);
        }
        throw new IllegalArgumentException("sceneScope must be a string mode name or object");
    }

    static int intOpt(final Map<?, ?> map, final String key, final int defaultValue) {
        return map.get(key) instanceof Number n ? n.intValue() : defaultValue;
    }

    static double doubleOpt(final Map<?, ?> map, final String key, final double defaultValue) {
        return map.get(key) instanceof Number n ? n.doubleValue() : defaultValue;
    }

    static boolean boolOpt(final Map<?, ?> map, final String key, final boolean defaultValue) {
        return map.get(key) instanceof Boolean b ? b : defaultValue;
    }

    record Archive(byte[] bytes, Map<String, Object> manifest, String sha256) {}

    static final class BoundedOutput extends OutputStream {
        private final ByteArrayOutputStream delegate = new ByteArrayOutputStream();
        private final int limit;

        BoundedOutput(final int limit) {
            this.limit = limit;
        }

        @Override
        public void write(final int b) {
            if (delegate.size() + 1 > limit) {
                throw new McpDomainSupport.Budget();
            }
            delegate.write(b);
        }

        @Override
        public void write(final byte[] b, final int off, final int len) {
            if (delegate.size() + len > limit) {
                throw new McpDomainSupport.Budget();
            }
            delegate.write(b, off, len);
        }

        byte[] toByteArray() {
            return delegate.toByteArray();
        }
    }
}
