package dev.turboism.plugin.mcp.domain.animation;

import static dev.turboism.plugin.mcp.domain.animation.McpAnimationExportDomain.*;

import dev.turboism.plugin.ioutils.PluginSha256;
import dev.turboism.plugin.mcp.domain.common.McpFileGrantDomain;
import dev.turboism.plugin.mcp.support.McpDomainSupport;
import dev.turboism.plugin.mcp.support.McpWriteResults;
import dev.turboism.plugin.mcp.transport.McpJobAwait;
import dev.turboism.plugin.mcp.transport.McpJobEvent;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.command.EditorAnimatedGifExportOptions;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorFileCommandOptions;
import dev.turboism.sdk.cubism.command.EditorFileCommandRequest;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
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
import dev.turboism.sdk.ui.UserFileMode;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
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

    interface AsyncExportPlan {
        String session();

        Set<String> extensions();

        EditorFileCommandOptions options();

        EditorOverwritePolicy overwritePolicy();

        Map<String, Object> source();

        Map<String, Object> request();

        long created();
    }

    @FunctionalInterface
    interface PlanFactory<P extends AsyncExportPlan> {
        P create(
                String session,
                EditorOverwritePolicy overwritePolicy,
                Map<String, Object> source,
                String sourceHash,
                Map<String, Object> request,
                long created);
    }

    record PlanDraft<P extends AsyncExportPlan>(
            Map<String, Object> source,
            PlanFactory<P> factory,
            String kindField,
            Object kindValue,
            Map<String, Object> extraResponseFields,
            Map<String, Object> errorResponse) {
        static <P extends AsyncExportPlan> PlanDraft<P> of(
                final Map<String, Object> source,
                final PlanFactory<P> factory,
                final String kindField,
                final Object kindValue,
                final Map<String, Object> extraResponseFields) {
            return new PlanDraft<>(source, factory, kindField, kindValue, extraResponseFields, null);
        }

        static <P extends AsyncExportPlan> PlanDraft<P> error(final Map<String, Object> errorResponse) {
            return new PlanDraft<>(null, null, null, null, null, errorResponse);
        }
    }

    interface AsyncExportStrategy<P extends AsyncExportPlan> {
        String eventTopic();

        String reportedCode();

        PlanDraft<P> preparePlan(Map<String, Object> args, String session, EditorOverwritePolicy overwritePolicy);

        void verifySource(AnimationDocument document, P plan);

        EditorFileCommand command(P plan);

        boolean requireBundle(P plan);

        default void onSourceVerified(final AsyncExportJob job, final P plan) {}

        default void populateOutput(final AsyncExportJob job, final Map<String, Object> out) {}
    }

    static final class AsyncExportJob {
        final Key key;
        final String fingerprint;
        final String startedAt = Instant.now().toString();
        final CompletableFuture<Void> completed = new CompletableFuture<>();
        Map<String, Object> request;
        Map<String, Object> resourceSummary;
        String phase = "QUEUED";
        String outcome = "RUNNING";
        String code = "QUEUED";
        String nativeStatus;
        String completedAt;
        boolean exportAdmitted;
        boolean writeAdmitted;
        boolean cancelRequested;
        boolean sourceVerified;
        boolean fileWriteConfirmed;
        McpFileGrantDomain.Lease lease;

        AsyncExportJob(final Key key, final String fingerprint, final Map<String, Object> request) {
            this.key = key;
            this.fingerprint = fingerprint;
            this.request = request;
        }
    }

    static final class AsyncExportLifecycle<P extends AsyncExportPlan> {
        private final McpAnimationExportDomain domain;
        private final AsyncExportStrategy<P> strategy;
        private final Map<String, P> plans = new LinkedHashMap<>();
        private final Map<Key, AsyncExportJob> jobs = new HashMap<>();
        private AsyncExportJob active;

        AsyncExportLifecycle(final McpAnimationExportDomain domain, final AsyncExportStrategy<P> strategy) {
            this.domain = domain;
            this.strategy = strategy;
        }

        Map<String, Object> plan(final Map<String, Object> args) {
            try {
                final String session = McpRequestRegistry.currentSessionId();
                if (session.isBlank()) {
                    return McpAnimationExportDomain.error("SESSION_REQUIRED");
                }
                final String operationId = McpDomainSupport.text(args.get("operationId"), 128);
                final String grantId = McpDomainSupport.text(args.get("grantId"), 128);
                final String overwritePolicyName = McpDomainSupport.text(args.get("overwritePolicy"), 64);
                final EditorOverwritePolicy overwritePolicy = EditorOverwritePolicy.valueOf(overwritePolicyName);
                final PlanDraft<P> draft = strategy.preparePlan(args, session, overwritePolicy);
                if (draft.errorResponse() != null) {
                    return draft.errorResponse();
                }
                final String sourceHash = McpWriteResults.digest(draft.source());
                final String snapshotId = UUID.randomUUID().toString();
                final Map<String, Object> request = Map.of(
                        "operationId",
                        operationId,
                        "snapshotId",
                        snapshotId,
                        "grantId",
                        grantId,
                        "overwritePolicy",
                        overwritePolicy.name());
                final P plan = draft.factory()
                        .create(
                                session,
                                overwritePolicy,
                                draft.source(),
                                sourceHash,
                                request,
                                domain.clock().getAsLong());
                synchronized (domain) {
                    if (domain.isClosed()) {
                        return McpAnimationExportDomain.error("UNAVAILABLE");
                    }
                    domain.prune();
                    while (plans.size() >= 16) {
                        plans.remove(plans.keySet().iterator().next());
                    }
                    plans.put(snapshotId, plan);
                }
                final Map<String, Object> out = new LinkedHashMap<>();
                out.put("ok", true);
                out.put("snapshotId", snapshotId);
                if (draft.kindField() != null) {
                    out.put(draft.kindField(), draft.kindValue());
                }
                out.put("source", draft.source());
                out.put("sourceHash", sourceHash);
                out.put("executeRequest", request);
                out.put("writeAdmission", "NOT_CHECKED");
                if (draft.extraResponseFields() != null) {
                    out.putAll(draft.extraResponseFields());
                }
                return McpWriteResults.envelope(out);
            } catch (RuntimeException failure) {
                return McpAnimationExportDomain.error(McpAnimationExportDomain.code(failure));
            }
        }

        Map<String, Object> start(final Map<String, Object> args) {
            synchronized (domain) {
                if (domain.isClosed() || domain.commands() == null) {
                    return McpAnimationExportDomain.error("UNAVAILABLE");
                }
                final String session = McpRequestRegistry.currentSessionId();
                if (session.isBlank()) {
                    return McpAnimationExportDomain.error("SESSION_REQUIRED");
                }
                final Key key = new Key(session, (String) args.get("operationId"));
                final String fingerprint = McpWriteResults.digest(args);
                final AsyncExportJob prior = jobs.get(key);
                if (prior != null) {
                    return fingerprint.equals(prior.fingerprint)
                            ? output(prior)
                            : McpAnimationExportDomain.error("OPERATION_ID_CONFLICT");
                }
                if (active != null) {
                    return McpAnimationExportDomain.error("EXPORT_BUSY");
                }
                if (McpWriteResults.sessionEntryCount(jobs, Key::session, session) >= 128) {
                    return McpAnimationExportDomain.error("RESULT_STORE_FULL");
                }
                final AsyncExportJob job = new AsyncExportJob(key, fingerprint, Map.copyOf(args));
                jobs.put(key, job);
                active = job;
                try {
                    domain.worker().execute(() -> perform(job));
                } catch (RejectedExecutionException unavailable) {
                    finish(job, "NOT_WRITTEN", "WORKER_UNAVAILABLE", null);
                }
                return output(job);
            }
        }

        private void perform(final AsyncExportJob job) {
            try {
                final record PreparedExport(EditorFileCommand command, EditorFileCommandRequest fileRequest) {}
                final PreparedExport prepared = McpRequestRegistry.inSession(
                        job.key.session(),
                        () -> domain.execution().ui(() -> {
                            check(job);
                            final P plan = getPlan(job);
                            final AnimationDocument document = domain.requireAnimationDocument();
                            strategy.verifySource(document, plan);
                            if (!domain.commands().isAvailable()) {
                                finish(job, "NOT_WRITTEN", "UNAVAILABLE", null);
                                return null;
                            }
                            final boolean requireBundle = strategy.requireBundle(plan);
                            synchronized (domain) {
                                check(job);
                                job.exportAdmitted = true;
                                job.sourceVerified = true;
                                strategy.onSourceVerified(job, plan);
                                job.phase = "WRITE_PENDING";
                                job.lease = domain.grants()
                                        .consume(
                                                job.key.session(),
                                                (String) job.request.get("grantId"),
                                                UserFileMode.WRITE,
                                                plan.extensions(),
                                                requireBundle);
                                check(job);
                                job.phase = "WRITING";
                                job.writeAdmitted = true;
                            }
                            final EditorFileCommand command = strategy.command(plan);
                            final EditorFileCommandRequest fileRequest = new EditorFileCommandRequest(
                                    command, job.lease.handle(), plan.overwritePolicy(), Optional.of(plan.options()));
                            return new PreparedExport(command, fileRequest);
                        }));
                if (prepared == null) {
                    return;
                }
                // Invoke commands.execute off the UI thread so export I/O and encoding do not block the Swing EDT.
                final EditorCommandResult result = domain.commands().execute(prepared.fileRequest());
                if (result == null || !prepared.command().id().equals(result.commandId())) {
                    finish(job, "OUTCOME_UNKNOWN", "RESULT_COMMAND_MISMATCH", null);
                } else if (result.executed()) {
                    job.fileWriteConfirmed = true;
                    finish(
                            job,
                            "WRITTEN",
                            strategy.reportedCode(),
                            result.status().name());
                } else if (result.status() == EditorCommandResult.Status.FAILED) {
                    finish(
                            job,
                            "OUTCOME_UNKNOWN",
                            "NATIVE_FAILED",
                            result.status().name());
                } else {
                    finish(
                            job,
                            "NOT_WRITTEN",
                            result.status().name(),
                            result.status().name());
                }
            } catch (CancellationException failure) {
                finish(job, "CANCELLED", "CANCELLED_BEFORE_WRITE", null);
            } catch (RuntimeException failure) {
                finish(
                        job,
                        job.writeAdmitted ? "OUTCOME_UNKNOWN" : "NOT_WRITTEN",
                        job.writeAdmitted ? "FILE_OUTCOME_UNKNOWN" : McpAnimationExportDomain.code(failure),
                        null);
            }
        }

        private P getPlan(final AsyncExportJob job) {
            synchronized (domain) {
                check(job);
                domain.prune();
                final P plan = plans.get(job.request.get("snapshotId"));
                if (plan == null || !plan.session().equals(job.key.session())) {
                    throw new NoSuchElementException();
                }
                if (!plan.request().equals(job.request)) {
                    throw new IllegalArgumentException();
                }
                return plan;
            }
        }

        private void check(final AsyncExportJob job) {
            synchronized (domain) {
                if (domain.isClosed() || job.cancelRequested || jobs.get(job.key) != job) {
                    throw new CancellationException();
                }
            }
        }

        private void finish(
                final AsyncExportJob job, final String outcome, final String code, final String nativeStatus) {
            final McpJobEvent event;
            synchronized (domain) {
                if (job.completedAt != null) {
                    return;
                }
                job.outcome = outcome;
                job.code = code;
                job.nativeStatus = nativeStatus;
                job.phase = "TERMINAL";
                job.completedAt = Instant.now().toString();
                job.request = null;
                if (job.lease != null) {
                    job.lease.close();
                    job.lease = null;
                }
                if (active == job) {
                    active = null;
                }
                job.completed.complete(null);
                event = new McpJobEvent(
                        job.key.session(),
                        strategy.eventTopic(),
                        job.key.id(),
                        job.outcome,
                        job.code,
                        "WRITTEN".equals(job.outcome));
            }
            domain.emitJobEvent(event);
        }

        Map<String, Object> result(final Map<String, Object> args) {
            final int awaitTimeoutMs;
            try {
                awaitTimeoutMs = McpJobAwait.parseTimeoutMs(args);
            } catch (IllegalArgumentException invalid) {
                return McpAnimationExportDomain.error("INVALID_ARGUMENT");
            }
            final Key key = new Key(McpRequestRegistry.currentSessionId(), (String) args.get("operationId"));
            final AsyncExportJob job;
            synchronized (domain) {
                if (domain.isClosed()) {
                    return McpAnimationExportDomain.error("UNAVAILABLE");
                }
                job = jobs.get(key);
                if (job == null) {
                    return McpAnimationExportDomain.error("NOT_FOUND");
                }
                if (awaitTimeoutMs <= 0 || job.completed.isDone()) {
                    return output(job);
                }
            }
            McpJobAwait.await(job.completed, awaitTimeoutMs);
            synchronized (domain) {
                if (domain.isClosed()) {
                    return McpAnimationExportDomain.error("UNAVAILABLE");
                }
                final AsyncExportJob current = jobs.get(key);
                return current == null ? McpAnimationExportDomain.error("NOT_FOUND") : output(current);
            }
        }

        Map<String, Object> cancel(final Map<String, Object> args) {
            synchronized (domain) {
                if (domain.isClosed()) {
                    return McpAnimationExportDomain.error("UNAVAILABLE");
                }
                final AsyncExportJob job =
                        jobs.get(new Key(McpRequestRegistry.currentSessionId(), (String) args.get("operationId")));
                if (job == null) {
                    return McpAnimationExportDomain.error("NOT_FOUND");
                }
                if (job.completedAt == null) {
                    job.cancelRequested = true;
                }
                return output(job);
            }
        }

        void pruneBefore(final long now, final long ttlNanos) {
            plans.values().removeIf(plan -> now - plan.created() >= ttlNanos);
        }

        void dropSession(final String session) {
            plans.values().removeIf(plan -> plan.session().equals(session));
            jobs.entrySet().removeIf(entry -> {
                if (!entry.getKey().session().equals(session)) {
                    return false;
                }
                entry.getValue().cancelRequested = true;
                entry.getValue().completed.complete(null);
                return true;
            });
        }

        void closeAll() {
            plans.clear();
            jobs.values().forEach(job -> {
                job.cancelRequested = true;
                job.completed.complete(null);
            });
        }

        private Map<String, Object> output(final AsyncExportJob job) {
            synchronized (domain) {
                final Map<String, Object> out = new LinkedHashMap<>();
                out.put("ok", Set.of("RUNNING", "WRITTEN").contains(job.outcome));
                out.put("operationId", job.key.id());
                out.put("phase", job.phase);
                out.put("outcome", job.outcome);
                out.put("code", job.code);
                out.put("nativeStatus", job.nativeStatus);
                out.put("startedAt", job.startedAt);
                out.put("completedAt", job.completedAt);
                out.put("exportAdmitted", job.exportAdmitted);
                out.put("writeAdmitted", job.writeAdmitted);
                out.put("cancelRequested", job.cancelRequested);
                out.put("sourceStateVerified", job.sourceVerified);
                out.put("fileWriteConfirmed", job.fileWriteConfirmed);
                strategy.populateOutput(job, out);
                return McpWriteResults.envelope(out);
            }
        }
    }
}
