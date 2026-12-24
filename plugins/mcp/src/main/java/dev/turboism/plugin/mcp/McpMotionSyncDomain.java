package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.*;
import static dev.turboism.plugin.mcp.McpWriteResults.envelope;

import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.MotionSyncSettings;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.sdk.ui.UserFileReadResult;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Exposes Cubism 5.1+ MotionSync settings inspection, transaction-eligible modeling settings
 * replacement, and non-dialog programmatic animation timeline baking through cohesive MCP tools.
 *
 * <p>Modeling-versus-animation Undo boundary: {@link #OP_REPLACE} mutates the active model's
 * {@code CMotionSyncSettings} on the modeling {@code EditMode} and joins ambient modeling
 * transactions, whereas {@link #OP_BAKE} mutates an animation scene timeline on the animation
 * document's {@code ACEditMode} / {@code AnimationBakingBridge} and therefore remains a standalone
 * Undo operation ({@code transactionEligible = false}).
 */
final class McpMotionSyncDomain {

    static final String READ = "turboism.motion_sync.read";
    static final String APPLY = "turboism.motion_sync.apply";

    static final String OP_REPLACE = "replace";
    static final String OP_BAKE = "bake";
    private static final List<String> OPERATIONS = List.of(OP_REPLACE, OP_BAKE);

    private static final int MAX_ID_LENGTH = 256;
    private static final int MAX_SETTINGS = 64;
    private static final int MAX_ITEMS = 128;
    private static final int MAX_AUDIO_BYTES = 64 * 1024 * 1024;
    private static final Set<String> READ_KEYS = Set.of();
    private static final Set<String> APPLY_KEYS = Set.of(
            "expectedState",
            "operation",
            "settings",
            "settingId",
            "audioGrantId",
            "framesPerSecond",
            "startFrame",
            "options",
            "target");
    private static final Set<String> STATE_KEYS = Set.of(
            "documentId",
            "modelId",
            "historyGeneration",
            "historyRevision",
            "historyDocumentBinding",
            "historyManagerBinding");

    private final UserFileAccessService userFiles;
    private final McpFileGrantDomain grants;
    private final McpExecutionBridge execution;
    private final Supplier<McpStoredAuthoringDomain.Context> contextSupplier;

    McpMotionSyncDomain(
            final UserFileAccessService userFiles,
            final McpFileGrantDomain grants,
            final McpExecutionBridge execution,
            final Supplier<McpStoredAuthoringDomain.Context> contextSupplier) {
        this.userFiles = Objects.requireNonNull(userFiles, "userFiles");
        this.grants = Objects.requireNonNull(grants, "grants");
        this.execution = Objects.requireNonNull(execution, "execution");
        this.contextSupplier = Objects.requireNonNull(contextSupplier, "contextSupplier");
    }

    McpToolCatalog tools() {
        final List<String> versions =
                ReviewedVersions.since("5.1.00").stream().sorted().toList();
        return McpToolCatalog.of(List.of(
                McpRegisteredTool.typed(
                        readDefinition(),
                        McpOperationEffect.READ,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.motion-sync.read",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                "read",
                                                McpOperationEffect.READ,
                                                true,
                                                McpVersionSupport.UndoVerification.NOT_APPLICABLE,
                                                versions,
                                                "Reads active model MotionSync settings on Cubism 5.1.00+ with a fresh state token."))),
                        execution,
                        this::read),
                McpRegisteredTool.typed(
                        applyDefinition(),
                        McpOperationEffect.UNDOABLE_WRITE,
                        McpExecutionAffinity.UI_THREAD,
                        true,
                        McpVersionSupport.exact(
                                "cubism.editor-model.motion-sync.write",
                                versions,
                                List.of(
                                        McpVersionSupport.OperationSupport.available(
                                                OP_REPLACE,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                true,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Replaces active model MotionSync settings and joins active authoring transactions."),
                                        McpVersionSupport.OperationSupport.available(
                                                OP_BAKE,
                                                McpOperationEffect.UNDOABLE_WRITE,
                                                false,
                                                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                                versions,
                                                "Analyzes an authorized WAV audio grant with Cubism's MotionSync engine and "
                                                        + "optionally bakes curves into an animation scene without opening UI dialogs. "
                                                        + "Standalone animation-timeline Undo write (not modeling-transaction eligible: "
                                                        + "targets the animation scene ACEditMode rather than the modeling EditMode)."))),
                        execution,
                        this::apply)));
    }

    private Map<String, Object> read(final Map<String, Object> args) {
        try {
            if (!READ_KEYS.containsAll(args.keySet())) {
                throw new IllegalArgumentException("Unknown argument in motion_sync.read");
            }
            final McpStoredAuthoringDomain.Context active = contextSupplier.get();
            final MotionSyncSettings settings = active.model().motionSyncSettings();
            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("state", active.binding());
            output.put("settingCount", settings.settings().size());
            output.put("settings", projectSettings(settings.settings()));
            return envelope(Collections.unmodifiableMap(output));
        } catch (RuntimeException failure) {
            return error(failure);
        }
    }

    private Map<String, Object> apply(final Map<String, Object> args) {
        try {
            if (!APPLY_KEYS.containsAll(args.keySet())) {
                throw new IllegalArgumentException("Unknown argument in motion_sync.apply");
            }
            final Map<String, Object> expectedState = parseExpectedState(args.get("expectedState"));
            final String operation = requiredText(args, "operation");
            if (!OPERATIONS.contains(operation)) {
                throw new IllegalArgumentException("operation must be one of " + String.join(", ", OPERATIONS));
            }

            final McpStoredAuthoringDomain.Context active = contextSupplier.get();
            if (!matchesState(expectedState, active.binding())) {
                return error(
                        "STALE_STATE",
                        "Document, model, or history state changed since expectedState was captured; "
                                + "re-read motion_sync.read.");
            }

            final CubismModel model = active.model();
            if (OP_REPLACE.equals(operation)) {
                return applyReplace(model, args);
            }
            return applyBake(model, args);
        } catch (RuntimeException failure) {
            return error(failure);
        }
    }

    private Map<String, Object> applyReplace(final CubismModel model, final Map<String, Object> args) {
        final List<MotionSyncSettings.Setting> parsed = parseSettings(args.get("settings"));
        final MotionSyncSettings updated = model.replaceMotionSyncSettings(new MotionSyncSettings.DocumentSpec(parsed));
        final Map<String, Object> output = new LinkedHashMap<>();
        output.put("ok", true);
        output.put("operation", OP_REPLACE);
        output.put("undoEnvelope", "STANDALONE_NATIVE_UNDO");
        output.put("settingCount", updated.settings().size());
        output.put("settings", projectSettings(updated.settings()));
        try {
            output.put("state", contextSupplier.get().binding());
        } catch (RuntimeException readbackFailure) {
            output.put("readbackUnavailable", true);
        }
        return envelope(Collections.unmodifiableMap(output));
    }

    private Map<String, Object> applyBake(final CubismModel model, final Map<String, Object> args) {
        final String settingId = requiredText(args, "settingId");
        final String audioGrantId = requiredText(args, "audioGrantId");
        final double framesPerSecond =
                args.containsKey("framesPerSecond") ? requiredDouble(args, "framesPerSecond") : 30.0;
        final int startFrame = args.containsKey("startFrame") ? requiredInt(args, "startFrame") : 0;
        final MotionSyncSettings.BakeOptions options = parseBakeOptions(args.get("options"));
        final Optional<MotionSyncSettings.BakeTarget> target = parseBakeTarget(args.get("target"));

        final String session = McpRequestRegistry.currentSessionId();
        final byte[] wavBytes;
        try (McpFileGrantDomain.Lease lease = grants.consume(session, audioGrantId, UserFileMode.READ, "wav")) {
            final UserFileReadResult<byte[]> read =
                    execution.stage(() -> userFiles.readBytesBounded(lease.handle(), MAX_AUDIO_BYTES));
            if (read == null || read.value().isEmpty() || read.truncated()) {
                throw new IllegalArgumentException("Failed to read authorized wav audio payload");
            }
            wavBytes = read.value().get();
        }

        Path tempAudio = null;
        try {
            tempAudio = Files.createTempFile("turboism-motionsync-", ".wav");
            Files.write(tempAudio, wavBytes);
            final MotionSyncSettings.BakeRequest request = new MotionSyncSettings.BakeRequest(
                    settingId, tempAudio, framesPerSecond, startFrame, options, target);
            final MotionSyncSettings.BakeResult result = model.bakeMotionSync(request);
            final Map<String, Object> output = new LinkedHashMap<>();
            output.put("ok", true);
            output.put("operation", OP_BAKE);
            output.put("undoEnvelope", result.keyframesWritten() > 0 ? "STANDALONE_NATIVE_UNDO" : "READ_ONLY_ANALYSIS");
            output.put("settingId", result.settingId());
            output.put("framesPerSecond", result.framesPerSecond());
            output.put("startFrame", result.startFrame());
            output.put("frameCount", result.frameCount());
            output.put("keyframesWritten", result.keyframesWritten());
            output.put(
                    "bakedParameterIds",
                    result.parameterKeyframes().keySet().stream()
                            .map(ParameterId::value)
                            .toList());
            final List<Map<String, Object>> curves =
                    new ArrayList<>(result.parameterKeyframes().size());
            for (final Map.Entry<ParameterId, List<MotionSyncSettings.BakedKeyframe>> entry :
                    result.parameterKeyframes().entrySet()) {
                final List<Map<String, Object>> keyframes =
                        new ArrayList<>(entry.getValue().size());
                for (final MotionSyncSettings.BakedKeyframe kf : entry.getValue()) {
                    keyframes.add(linked(entry("frame", kf.frame()), entry("value", kf.value())));
                }
                curves.add(linked(
                        entry("parameterId", entry.getKey().value()),
                        entry("keyframes", Collections.unmodifiableList(keyframes))));
            }
            output.put("parameterKeyframes", Collections.unmodifiableList(curves));
            try {
                output.put("state", contextSupplier.get().binding());
            } catch (RuntimeException readbackFailure) {
                output.put("readbackUnavailable", true);
            }
            return envelope(Collections.unmodifiableMap(output));
        } catch (IOException io) {
            throw new IllegalStateException("Failed to stage authorized WAV audio for MotionSync baking", io);
        } finally {
            if (tempAudio != null) {
                try {
                    Files.deleteIfExists(tempAudio);
                } catch (IOException ignored) {
                    // Best-effort cleanup of temp staging file.
                }
            }
        }
    }

    private static List<Map<String, Object>> projectSettings(final List<MotionSyncSettings.Setting> settings) {
        final List<Map<String, Object>> rows = new ArrayList<>(settings.size());
        for (final MotionSyncSettings.Setting setting : settings) {
            final Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", setting.id());
            row.put("name", setting.name());
            row.put("readyForAnalyze", setting.readyForAnalyze());
            final MotionSyncSettings.PostProcessing pp = setting.postProcessing();
            row.put(
                    "postProcessing",
                    linked(
                            entry("blendPercentage", pp.blendPercentage()),
                            entry("smoothAmount", pp.smoothAmount()),
                            entry("sampleRate", pp.sampleRate())));
            final MotionSyncSettings.Mapping mapping = setting.mapping();
            final List<Map<String, Object>> cubismParams =
                    new ArrayList<>(mapping.cubismParameters().size());
            for (final MotionSyncSettings.CubismParameter p : mapping.cubismParameters()) {
                cubismParams.add(linked(
                        entry("parameterId", p.parameterId().value()),
                        entry("name", p.name()),
                        entry("min", p.min()),
                        entry("max", p.max()),
                        entry("damper", p.damper()),
                        entry("smooth", p.smooth())));
            }
            final List<Map<String, Object>> audioParams =
                    new ArrayList<>(mapping.audioParameters().size());
            for (final MotionSyncSettings.AudioParameter a : mapping.audioParameters()) {
                final Map<String, Object> audioMap = new LinkedHashMap<>();
                audioMap.put("audioId", a.audioId());
                audioMap.put("name", a.name());
                a.min().ifPresent(v -> audioMap.put("min", v));
                a.max().ifPresent(v -> audioMap.put("max", v));
                audioMap.put("scale", a.scale());
                audioMap.put("enabled", a.enabled());
                audioParams.add(Collections.unmodifiableMap(audioMap));
            }
            final List<Map<String, Object>> mappingItems =
                    new ArrayList<>(mapping.mappingItems().size());
            for (final Map.Entry<String, MotionSyncSettings.MappingItem> entry :
                    mapping.mappingItems().entrySet()) {
                final MotionSyncSettings.MappingItem item = entry.getValue();
                final List<Map<String, Object>> detailsList =
                        new ArrayList<>(item.details().size());
                for (final Map.Entry<ParameterId, MotionSyncSettings.MappingDetail> dEntry :
                        item.details().entrySet()) {
                    final Map<String, Object> detailObj = new LinkedHashMap<>();
                    detailObj.put("parameterId", dEntry.getKey().value());
                    if (dEntry.getValue() instanceof MotionSyncSettings.ShapeDetail shape) {
                        detailObj.put("type", "SHAPE");
                        detailObj.put("audioId", shape.audioId());
                        detailObj.put("target", shape.target());
                    } else if (dEntry.getValue() instanceof MotionSyncSettings.InfluencyDetail inf) {
                        detailObj.put("type", "INFLUENCY");
                        detailObj.put("audioId", inf.audioId());
                        detailObj.put("influence", inf.influence());
                        detailObj.put("scale", inf.scale());
                        detailObj.put("reverse", inf.reverse());
                    }
                    detailsList.add(Collections.unmodifiableMap(detailObj));
                }
                mappingItems.add(linked(
                        entry("audioId", item.audioId()),
                        entry("type", item.type().name()),
                        entry("details", Collections.unmodifiableList(detailsList))));
            }
            row.put(
                    "mapping",
                    linked(
                            entry("syncType", mapping.syncType().name()),
                            entry("useCase", mapping.useCase().name()),
                            entry("cubismParameters", cubismParams),
                            entry("audioParameters", audioParams),
                            entry("mappingItems", Collections.unmodifiableList(mappingItems))));
            rows.add(Collections.unmodifiableMap(row));
        }
        return Collections.unmodifiableList(rows);
    }

    private static List<MotionSyncSettings.Setting> parseSettings(final Object raw) {
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException("settings must be an array");
        }
        if (list.size() > MAX_SETTINGS) {
            throw new IllegalArgumentException("settings exceeds maximum size " + MAX_SETTINGS);
        }
        final List<MotionSyncSettings.Setting> result = new ArrayList<>(list.size());
        for (final Object item : list) {
            final Map<String, Object> map = asMap(item, "setting");
            final String id = requiredText(map, "id");
            final String name = optionalText(map, "name", "");
            final Map<String, Object> ppMap = asMap(map.get("postProcessing"), "postProcessing");
            final MotionSyncSettings.PostProcessing pp = new MotionSyncSettings.PostProcessing(
                    requiredFloat(ppMap, "blendPercentage"),
                    requiredInt(ppMap, "smoothAmount"),
                    requiredFloat(ppMap, "sampleRate"));
            final Map<String, Object> mMap = asMap(map.get("mapping"), "mapping");
            final MotionSyncSettings.SyncType syncType =
                    MotionSyncSettings.SyncType.valueOf(optionalText(mMap, "syncType", "CRI"));
            final MotionSyncSettings.UseCaseType useCase =
                    MotionSyncSettings.UseCaseType.valueOf(optionalText(mMap, "useCase", "MOUTH"));
            final List<MotionSyncSettings.CubismParameter> cubismParams =
                    parseCubismParameters(mMap.get("cubismParameters"));
            final List<MotionSyncSettings.AudioParameter> audioParams =
                    parseAudioParameters(mMap.get("audioParameters"));
            final Map<String, MotionSyncSettings.MappingItem> mappingItems =
                    parseMappingItems(mMap.get("mappingItems"));
            final MotionSyncSettings.Mapping mapping =
                    new MotionSyncSettings.Mapping(syncType, useCase, cubismParams, audioParams, mappingItems);
            result.add(new MotionSyncSettings.Setting(id, name, true, pp, mapping));
        }
        return result;
    }

    private static List<MotionSyncSettings.CubismParameter> parseCubismParameters(final Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list) || list.size() > MAX_ITEMS) {
            throw new IllegalArgumentException("cubismParameters must be an array up to " + MAX_ITEMS + " entries");
        }
        final List<MotionSyncSettings.CubismParameter> result = new ArrayList<>(list.size());
        for (final Object entry : list) {
            final Map<String, Object> map = asMap(entry, "cubismParameter");
            result.add(new MotionSyncSettings.CubismParameter(
                    new ParameterId(requiredText(map, "parameterId")),
                    optionalText(map, "name", ""),
                    requiredFloat(map, "min"),
                    requiredFloat(map, "max"),
                    requiredFloat(map, "damper"),
                    requiredInt(map, "smooth")));
        }
        return result;
    }

    private static List<MotionSyncSettings.AudioParameter> parseAudioParameters(final Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list) || list.size() > MAX_ITEMS) {
            throw new IllegalArgumentException("audioParameters must be an array up to " + MAX_ITEMS + " entries");
        }
        final List<MotionSyncSettings.AudioParameter> result = new ArrayList<>(list.size());
        for (final Object entry : list) {
            final Map<String, Object> map = asMap(entry, "audioParameter");
            result.add(new MotionSyncSettings.AudioParameter(
                    requiredText(map, "audioId"),
                    optionalText(map, "name", ""),
                    optionalFloat(map, "min"),
                    optionalFloat(map, "max"),
                    requiredFloat(map, "scale"),
                    optionalBoolean(map, "enabled", true)));
        }
        return result;
    }

    private static Map<String, MotionSyncSettings.MappingItem> parseMappingItems(final Object raw) {
        if (raw == null) {
            return Map.of();
        }
        if (!(raw instanceof List<?> list) || list.size() > MAX_ITEMS) {
            throw new IllegalArgumentException("mappingItems must be an array up to " + MAX_ITEMS + " entries");
        }
        final Map<String, MotionSyncSettings.MappingItem> result = new LinkedHashMap<>(list.size());
        for (final Object entry : list) {
            final Map<String, Object> itemMap = asMap(entry, "mappingItem");
            final String audioId = requiredText(itemMap, "audioId");
            final MotionSyncSettings.MappingType type =
                    MotionSyncSettings.MappingType.valueOf(requiredText(itemMap, "type"));
            final Object detailsRawObj = itemMap.get("details");
            if (!(detailsRawObj instanceof List<?> detailsList) || detailsList.size() > MAX_ITEMS) {
                throw new IllegalArgumentException("details must be an array up to " + MAX_ITEMS + " entries");
            }
            final Map<ParameterId, MotionSyncSettings.MappingDetail> details = new LinkedHashMap<>(detailsList.size());
            for (final Object detailEntry : detailsList) {
                final Map<String, Object> dMap = asMap(detailEntry, "detail");
                final ParameterId paramId = new ParameterId(requiredText(dMap, "parameterId"));
                final String detailAudioId = optionalText(dMap, "audioId", audioId);
                final MotionSyncSettings.MappingDetail detail =
                        switch (type) {
                            case SHAPE ->
                                new MotionSyncSettings.ShapeDetail(detailAudioId, requiredFloat(dMap, "target"));
                            case INFLUENCY ->
                                new MotionSyncSettings.InfluencyDetail(
                                        detailAudioId,
                                        requiredFloat(dMap, "influence"),
                                        requiredFloat(dMap, "scale"),
                                        optionalBoolean(dMap, "reverse", false));
                        };
                details.put(paramId, detail);
            }
            result.put(audioId, new MotionSyncSettings.MappingItem(audioId, type, details));
        }
        return result;
    }

    private static MotionSyncSettings.BakeOptions parseBakeOptions(final Object raw) {
        if (raw == null) {
            return MotionSyncSettings.BakeOptions.defaults();
        }
        final Map<String, Object> map = asMap(raw, "options");
        final boolean makingCurve = optionalBoolean(map, "makingCurve", true);
        final boolean adjustTrackLength = optionalBoolean(map, "adjustTrackLength", false);
        final float audioLevelLimit = map.containsKey("audioLevelLimit") ? requiredFloat(map, "audioLevelLimit") : 0.0f;
        final float audioLevelEffectRatio =
                map.containsKey("audioLevelEffectRatio") ? requiredFloat(map, "audioLevelEffectRatio") : 1.0f;
        return new MotionSyncSettings.BakeOptions(
                makingCurve, adjustTrackLength, audioLevelLimit, audioLevelEffectRatio);
    }

    private static Optional<MotionSyncSettings.BakeTarget> parseBakeTarget(final Object raw) {
        if (raw == null) {
            return Optional.empty();
        }
        final Map<String, Object> map = asMap(raw, "target");
        return Optional.of(new MotionSyncSettings.BakeTarget(
                requiredText(map, "animationName"), requiredText(map, "sceneGuid"), requiredText(map, "trackGuid")));
    }

    private static Map<String, Object> asMap(final Object raw, final String name) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(name + " must be an object");
        }
        final Map<String, Object> result = new LinkedHashMap<>();
        for (final Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                throw new IllegalArgumentException(name + " keys must be strings");
            }
            result.put(key, entry.getValue());
        }
        return result;
    }

    private static String requiredText(final Map<String, Object> map, final String key) {
        final Object raw = map.get(key);
        if (!(raw instanceof String text) || text.isBlank() || text.length() > MAX_ID_LENGTH) {
            throw new IllegalArgumentException(key + " must be a non-blank string up to " + MAX_ID_LENGTH + " chars");
        }
        return text;
    }

    private static String optionalText(final Map<String, Object> map, final String key, final String fallback) {
        final Object raw = map.get(key);
        if (raw == null) {
            return fallback;
        }
        if (!(raw instanceof String text) || text.length() > MAX_ID_LENGTH) {
            throw new IllegalArgumentException(key + " must be a string up to " + MAX_ID_LENGTH + " chars");
        }
        return text;
    }

    private static float requiredFloat(final Map<String, Object> map, final String key) {
        final Object raw = map.get(key);
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(key + " must be a finite number");
        }
        final float value = number.floatValue();
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException(key + " must be a finite number");
        }
        return value;
    }

    private static Optional<Float> optionalFloat(final Map<String, Object> map, final String key) {
        final Object raw = map.get(key);
        if (raw == null) {
            return Optional.empty();
        }
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(key + " must be a finite number");
        }
        final float value = number.floatValue();
        if (!Float.isFinite(value)) {
            throw new IllegalArgumentException(key + " must be a finite number");
        }
        return Optional.of(value);
    }

    private static double requiredDouble(final Map<String, Object> map, final String key) {
        final Object raw = map.get(key);
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(key + " must be a finite number");
        }
        final double value = number.doubleValue();
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(key + " must be a finite number");
        }
        return value;
    }

    private static int requiredInt(final Map<String, Object> map, final String key) {
        final Object raw = map.get(key);
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException(key + " must be an integer");
        }
        return number.intValue();
    }

    private static boolean optionalBoolean(final Map<String, Object> map, final String key, final boolean fallback) {
        final Object raw = map.get(key);
        if (raw == null) {
            return fallback;
        }
        if (!(raw instanceof Boolean flag)) {
            throw new IllegalArgumentException(key + " must be a boolean");
        }
        return flag;
    }

    private static Map<String, Object> parseExpectedState(final Object raw) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("expectedState must be an object");
        }
        final Map<String, Object> result = new LinkedHashMap<>();
        for (final Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String key) || !STATE_KEYS.contains(key)) {
                throw new IllegalArgumentException("Unknown key in expectedState: " + entry.getKey());
            }
            result.put(key, entry.getValue());
        }
        if (!result.keySet().containsAll(List.of("documentId", "modelId", "historyGeneration", "historyRevision"))) {
            throw new IllegalArgumentException(
                    "expectedState must include documentId, modelId, historyGeneration, and historyRevision");
        }
        return result;
    }

    private static boolean matchesState(final Map<String, Object> expected, final Map<String, Object> actual) {
        if (!Objects.equals(expected.get("documentId"), actual.get("documentId"))
                || !Objects.equals(expected.get("modelId"), actual.get("modelId"))) {
            return false;
        }
        if (!longEquals(expected.get("historyGeneration"), actual.get("historyGeneration"))
                || !longEquals(expected.get("historyRevision"), actual.get("historyRevision"))) {
            return false;
        }
        if (expected.containsKey("historyDocumentBinding")
                && !Objects.equals(expected.get("historyDocumentBinding"), actual.get("historyDocumentBinding"))) {
            return false;
        }
        if (expected.containsKey("historyManagerBinding")
                && !Objects.equals(expected.get("historyManagerBinding"), actual.get("historyManagerBinding"))) {
            return false;
        }
        return true;
    }

    private static boolean longEquals(final Object left, final Object right) {
        if (!(left instanceof Number l) || !(right instanceof Number r)) {
            return false;
        }
        return l.longValue() == r.longValue();
    }

    private static Map<String, Object> error(final RuntimeException failure) {
        final String code;
        if (failure instanceof CubismPermissionException) {
            code = "PERMISSION_DENIED";
        } else if (failure instanceof UnsupportedOperationException) {
            code = "UNSUPPORTED";
        } else if (failure instanceof NoSuchElementException) {
            code = "NOT_FOUND";
        } else if (failure instanceof IllegalArgumentException) {
            code = "INVALID_ARGUMENT";
        } else {
            code = "FAILED";
        }
        return error(code, McpJsonSupport.safeMessage(failure));
    }

    private static Map<String, Object> error(final String code, final String message) {
        return McpWriteResults.toolResult(
                linked(entry("ok", false), entry("error", code), entry("message", message)), true);
    }

    private static Map<String, Object> stateSchema() {
        return object(
                linked(
                        entry("documentId", text(MAX_ID_LENGTH)),
                        entry("modelId", text(MAX_ID_LENGTH)),
                        entry("historyGeneration", nonNegativeInteger()),
                        entry("historyRevision", nonNegativeInteger()),
                        entry("historyDocumentBinding", text(MAX_ID_LENGTH)),
                        entry("historyManagerBinding", text(MAX_ID_LENGTH))),
                List.of("documentId", "modelId", "historyGeneration", "historyRevision"));
    }

    private static Map<String, Object> settingSchema() {
        final Map<String, Object> postProcSchema = object(
                linked(
                        entry("blendPercentage", Map.of("type", "number")),
                        entry("smoothAmount", nonNegativeInteger()),
                        entry("sampleRate", Map.of("type", "number"))),
                List.of("blendPercentage", "smoothAmount", "sampleRate"));
        final Map<String, Object> cubismParamSchema = object(
                linked(
                        entry("parameterId", text(MAX_ID_LENGTH)),
                        entry("name", text(MAX_ID_LENGTH)),
                        entry("min", Map.of("type", "number")),
                        entry("max", Map.of("type", "number")),
                        entry("damper", Map.of("type", "number")),
                        entry("smooth", nonNegativeInteger())),
                List.of("parameterId", "name", "min", "max", "damper", "smooth"));
        final Map<String, Object> audioParamSchema = object(
                linked(
                        entry("audioId", text(MAX_ID_LENGTH)),
                        entry("name", text(MAX_ID_LENGTH)),
                        entry("min", Map.of("type", "number")),
                        entry("max", Map.of("type", "number")),
                        entry("scale", Map.of("type", "number")),
                        entry("enabled", Map.of("type", "boolean"))),
                List.of("audioId", "name", "scale", "enabled"));
        final Map<String, Object> detailSchema = object(
                linked(
                        entry("parameterId", text(MAX_ID_LENGTH)),
                        entry("type", Map.of("type", "string", "enum", List.of("SHAPE", "INFLUENCY"))),
                        entry("audioId", text(MAX_ID_LENGTH)),
                        entry("target", Map.of("type", "number")),
                        entry("influence", Map.of("type", "number")),
                        entry("scale", Map.of("type", "number")),
                        entry("reverse", Map.of("type", "boolean"))),
                List.of("parameterId", "type", "audioId"));
        final Map<String, Object> mappingItemSchema = object(
                linked(
                        entry("audioId", text(MAX_ID_LENGTH)),
                        entry("type", Map.of("type", "string", "enum", List.of("SHAPE", "INFLUENCY"))),
                        entry("details", Map.of("type", "array", "items", detailSchema))),
                List.of("audioId", "type", "details"));
        final Map<String, Object> mappingSchema = object(
                linked(
                        entry("syncType", Map.of("type", "string", "enum", List.of("CRI"))),
                        entry("useCase", Map.of("type", "string", "enum", List.of("MOUTH", "COMMON"))),
                        entry("cubismParameters", Map.of("type", "array", "items", cubismParamSchema)),
                        entry("audioParameters", Map.of("type", "array", "items", audioParamSchema)),
                        entry("mappingItems", Map.of("type", "array", "items", mappingItemSchema))),
                List.of("syncType", "useCase", "cubismParameters", "audioParameters", "mappingItems"));
        return object(
                linked(
                        entry("id", text(MAX_ID_LENGTH)),
                        entry("name", text(MAX_ID_LENGTH)),
                        entry("readyForAnalyze", Map.of("type", "boolean")),
                        entry("postProcessing", postProcSchema),
                        entry("mapping", mappingSchema)),
                List.of("id", "name", "readyForAnalyze", "postProcessing", "mapping"));
    }

    private static Map<String, Object> readOutputSchema() {
        return object(
                linked(
                        entry("ok", Map.of("type", "boolean")),
                        entry("state", stateSchema()),
                        entry("settingCount", nonNegativeInteger()),
                        entry("settings", Map.of("type", "array", "items", settingSchema())),
                        entry("error", Map.of("type", "string")),
                        entry("message", Map.of("type", "string"))),
                List.of("ok"));
    }

    private static Map<String, Object> applyOutputSchema() {
        final Map<String, Object> keyframeSchema = object(
                linked(entry("frame", nonNegativeInteger()), entry("value", Map.of("type", "number"))),
                List.of("frame", "value"));
        final Map<String, Object> parameterCurveSchema = object(
                linked(
                        entry("parameterId", text(MAX_ID_LENGTH)),
                        entry("keyframes", Map.of("type", "array", "items", keyframeSchema))),
                List.of("parameterId", "keyframes"));
        return object(
                linked(
                        entry("ok", Map.of("type", "boolean")),
                        entry("operation", Map.of("type", "string", "enum", OPERATIONS)),
                        entry("undoEnvelope", Map.of("type", "string")),
                        entry("state", stateSchema()),
                        entry("settingCount", nonNegativeInteger()),
                        entry("settings", Map.of("type", "array", "items", settingSchema())),
                        entry("settingId", text(MAX_ID_LENGTH)),
                        entry("framesPerSecond", Map.of("type", "number")),
                        entry("startFrame", nonNegativeInteger()),
                        entry("frameCount", nonNegativeInteger()),
                        entry("keyframesWritten", nonNegativeInteger()),
                        entry("bakedParameterIds", Map.of("type", "array", "items", text(MAX_ID_LENGTH))),
                        entry("parameterKeyframes", Map.of("type", "array", "items", parameterCurveSchema)),
                        entry("readbackUnavailable", Map.of("type", "boolean")),
                        entry("error", Map.of("type", "string")),
                        entry("message", Map.of("type", "string"))),
                List.of("ok"));
    }

    private static Map<String, Object> readDefinition() {
        return linked(
                entry("name", READ),
                entry("title", "Read MotionSync Settings"),
                entry(
                        "description",
                        "Reads the active model's MotionSync settings (CMotionSyncSettingSourceSet) on Cubism "
                                + "5.1.00–5.3.05 and returns a fresh state token for turboism.motion_sync.apply."),
                entry("inputSchema", object(Map.of(), List.of())),
                entry("outputSchema", readOutputSchema()),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", true,
                                "destructiveHint", false,
                                "idempotentHint", true,
                                "openWorldHint", false)));
    }

    private static Map<String, Object> applyDefinition() {
        final Map<String, Object> inputSchema = object(
                linked(
                        entry("expectedState", stateSchema()),
                        entry("operation", Map.of("type", "string", "enum", OPERATIONS)),
                        entry("settings", Map.of("type", "array", "items", Map.of("type", "object"))),
                        entry("settingId", text(MAX_ID_LENGTH)),
                        entry("audioGrantId", text(MAX_ID_LENGTH)),
                        entry("framesPerSecond", Map.of("type", "number")),
                        entry("startFrame", nonNegativeInteger()),
                        entry("options", Map.of("type", "object")),
                        entry("target", Map.of("type", "object"))),
                List.of("expectedState", "operation"));
        return linked(
                entry("name", APPLY),
                entry("title", "Replace or Bake MotionSync Settings"),
                entry(
                        "description",
                        "Replaces MotionSync settings (operation='replace') or runs non-dialog MotionSync analysis "
                                + "and curve baking from an authorized WAV grant (operation='bake') on Cubism "
                                + "5.1.00–5.3.05. All parameter IDs are validated against the active model before "
                                + "mutation. Requires a fresh expectedState token from turboism.motion_sync.read."),
                entry("inputSchema", inputSchema),
                entry("outputSchema", applyOutputSchema()),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", false,
                                "destructiveHint", false,
                                "idempotentHint", false,
                                "openWorldHint", false)));
    }
}
