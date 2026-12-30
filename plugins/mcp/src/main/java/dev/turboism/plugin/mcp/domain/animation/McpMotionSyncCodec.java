package dev.turboism.plugin.mcp.domain.animation;

import static dev.turboism.plugin.mcp.domain.animation.McpMotionSyncDomain.MAX_ID_LENGTH;
import static dev.turboism.plugin.mcp.domain.animation.McpMotionSyncDomain.MAX_ITEMS;
import static dev.turboism.plugin.mcp.domain.animation.McpMotionSyncDomain.MAX_SETTINGS;
import static dev.turboism.plugin.mcp.domain.animation.McpMotionSyncDomain.OP_BAKE;
import static dev.turboism.plugin.mcp.domain.animation.McpMotionSyncDomain.OP_REPLACE;
import static dev.turboism.plugin.mcp.support.McpDomainSupport.optionalBoolean;
import static dev.turboism.plugin.mcp.support.McpDomainSupport.requiredText;
import static dev.turboism.plugin.mcp.support.McpDomainSupport.unsupportedError;
import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.linked;
import static dev.turboism.plugin.mcp.support.McpWriteResults.envelope;

import dev.turboism.plugin.ioutils.PluginAtomicFiles;
import dev.turboism.plugin.mcp.domain.animation.McpMotionSyncDomain.BakeInputs;
import dev.turboism.plugin.mcp.support.McpToolArgParsers;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.MotionSyncSettings;
import dev.turboism.sdk.cubism.motionsync.MotionSyncService;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Request parsers, headless execution helpers, and JSON projections for {@link McpMotionSyncDomain}.
 */
final class McpMotionSyncCodec {

    private static final Set<String> ANALYZE_HEADLESS_KEYS = Set.of(
            "operation",
            "audioGrantId",
            "pcmSamples",
            "sampleRate",
            "settingId",
            "setting",
            "mapping",
            "framesPerSecond",
            "startFrame",
            "endFrame",
            "frameStep",
            "audioLevelEffectRatio");

    private McpMotionSyncCodec() {}

    static Map<String, Object> staleStateError() {
        return unsupportedError(
                "STALE_STATE",
                "Document, model, or history state changed since expectedState was captured; "
                        + "re-read motion_sync.read.");
    }

    static BakeInputs parseBakeInputs(final Map<String, Object> args) {
        final String settingId = requiredText(args, "settingId");
        final String audioGrantId = requiredText(args, "audioGrantId");
        final double framesPerSecond =
                args.containsKey("framesPerSecond") ? McpToolArgParsers.requiredDouble(args, "framesPerSecond") : 30.0;
        final int startFrame = args.containsKey("startFrame") ? McpToolArgParsers.requiredInt(args, "startFrame") : 0;
        final MotionSyncSettings.BakeOptions options = parseBakeOptions(args.get("options"));
        final Optional<MotionSyncSettings.BakeTarget> target = parseBakeTarget(args.get("target"));
        return new BakeInputs(settingId, audioGrantId, framesPerSecond, startFrame, options, target);
    }

    static Map<String, Object> projectReplaceOutput(
            final MotionSyncSettings updated, final Map<String, Object> state, final boolean readbackUnavailable) {
        final Map<String, Object> output = new LinkedHashMap<>();
        output.put("ok", true);
        output.put("operation", OP_REPLACE);
        output.put("undoEnvelope", "STANDALONE_NATIVE_UNDO");
        output.put("settingCount", updated.settings().size());
        output.put("settings", projectSettings(updated.settings()));
        if (readbackUnavailable) {
            output.put("readbackUnavailable", true);
        } else {
            output.put("state", state);
        }
        return envelope(Collections.unmodifiableMap(output));
    }

    static Map<String, Object> projectBakeOutput(
            final MotionSyncSettings.BakeResult result,
            final Map<String, Object> state,
            final boolean readbackUnavailable) {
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
        if (readbackUnavailable) {
            output.put("readbackUnavailable", true);
        } else {
            output.put("state", state);
        }
        return envelope(Collections.unmodifiableMap(output));
    }

    static List<Map<String, Object>> projectSettings(final List<MotionSyncSettings.Setting> settings) {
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

    static List<MotionSyncSettings.Setting> parseSettings(final Object raw) {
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
            final String name = McpToolArgParsers.optionalRawString(map, "name", MAX_ID_LENGTH, "");
            final Map<String, Object> ppMap = asMap(map.get("postProcessing"), "postProcessing");
            final MotionSyncSettings.PostProcessing pp = new MotionSyncSettings.PostProcessing(
                    McpToolArgParsers.requiredFloat(ppMap, "blendPercentage"),
                    McpToolArgParsers.requiredInt(ppMap, "smoothAmount"),
                    McpToolArgParsers.requiredFloat(ppMap, "sampleRate"));
            final Map<String, Object> mMap = asMap(map.get("mapping"), "mapping");
            final MotionSyncSettings.SyncType syncType = MotionSyncSettings.SyncType.valueOf(
                    McpToolArgParsers.optionalRawString(mMap, "syncType", MAX_ID_LENGTH, "CRI"));
            final MotionSyncSettings.UseCaseType useCase = MotionSyncSettings.UseCaseType.valueOf(
                    McpToolArgParsers.optionalRawString(mMap, "useCase", MAX_ID_LENGTH, "MOUTH"));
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

    static List<MotionSyncSettings.CubismParameter> parseCubismParameters(final Object raw) {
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
                    McpToolArgParsers.optionalRawString(map, "name", MAX_ID_LENGTH, ""),
                    McpToolArgParsers.requiredFloat(map, "min"),
                    McpToolArgParsers.requiredFloat(map, "max"),
                    McpToolArgParsers.requiredFloat(map, "damper"),
                    McpToolArgParsers.requiredInt(map, "smooth")));
        }
        return result;
    }

    static List<MotionSyncSettings.AudioParameter> parseAudioParameters(final Object raw) {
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
                    McpToolArgParsers.optionalRawString(map, "name", MAX_ID_LENGTH, ""),
                    McpToolArgParsers.optionalFloatValue(map, "min"),
                    McpToolArgParsers.optionalFloatValue(map, "max"),
                    McpToolArgParsers.requiredFloat(map, "scale"),
                    optionalBoolean(map, "enabled", true)));
        }
        return result;
    }

    static Map<String, MotionSyncSettings.MappingItem> parseMappingItems(final Object raw) {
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
                final String detailAudioId =
                        McpToolArgParsers.optionalRawString(dMap, "audioId", MAX_ID_LENGTH, audioId);
                final MotionSyncSettings.MappingDetail detail =
                        switch (type) {
                            case SHAPE ->
                                new MotionSyncSettings.ShapeDetail(
                                        detailAudioId, McpToolArgParsers.requiredFloat(dMap, "target"));
                            case INFLUENCY ->
                                new MotionSyncSettings.InfluencyDetail(
                                        detailAudioId,
                                        McpToolArgParsers.requiredFloat(dMap, "influence"),
                                        McpToolArgParsers.requiredFloat(dMap, "scale"),
                                        optionalBoolean(dMap, "reverse", false));
                        };
                details.put(paramId, detail);
            }
            result.put(audioId, new MotionSyncSettings.MappingItem(audioId, type, details));
        }
        return result;
    }

    static MotionSyncSettings.BakeOptions parseBakeOptions(final Object raw) {
        if (raw == null) {
            return MotionSyncSettings.BakeOptions.defaults();
        }
        final Map<String, Object> map = asMap(raw, "options");
        final boolean makingCurve = optionalBoolean(map, "makingCurve", true);
        final boolean adjustTrackLength = optionalBoolean(map, "adjustTrackLength", false);
        final float audioLevelLimit =
                map.containsKey("audioLevelLimit") ? McpToolArgParsers.requiredFloat(map, "audioLevelLimit") : 0.0f;
        final float audioLevelEffectRatio = map.containsKey("audioLevelEffectRatio")
                ? McpToolArgParsers.requiredFloat(map, "audioLevelEffectRatio")
                : 1.0f;
        return new MotionSyncSettings.BakeOptions(
                makingCurve, adjustTrackLength, audioLevelLimit, audioLevelEffectRatio);
    }

    static Optional<MotionSyncSettings.BakeTarget> parseBakeTarget(final Object raw) {
        if (raw == null) {
            return Optional.empty();
        }
        final Map<String, Object> map = asMap(raw, "target");
        return Optional.of(new MotionSyncSettings.BakeTarget(
                requiredText(map, "animationName"), requiredText(map, "sceneGuid"), requiredText(map, "trackGuid")));
    }

    static Map<String, Object> asMap(final Object raw, final String name) {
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

    static Map<String, Object> projectIoExportOutput(
            final String operation,
            final MotionSyncService.MotionSyncJsonExportResult result,
            final boolean writtenToGrant) {
        final Map<String, Object> output = new LinkedHashMap<>();
        output.put("ok", true);
        output.put("operation", operation);
        output.put("available", result.available());
        output.put("settingCount", result.settingCount());
        if (writtenToGrant) {
            output.put("undoEnvelope", "EXTERNAL_FILE_WRITE");
            output.put("writtenToGrant", true);
        } else {
            output.put("json", result.json());
        }
        return envelope(Collections.unmodifiableMap(output));
    }

    static Map<String, Object> projectIoImportOutput(
            final String operation,
            final MotionSyncService.MotionSyncJsonImportResult imported,
            final Map<String, Object> state,
            final boolean readbackUnavailable) {
        final Map<String, Object> output = new LinkedHashMap<>();
        output.put("ok", true);
        output.put("operation", operation);
        output.put("available", imported.available());
        output.put("undoEnvelope", "STANDALONE_NATIVE_UNDO");
        output.put("importedSettingCount", imported.importedSettingCount());
        output.put(
                "settings",
                imported.settings() == null
                        ? List.of()
                        : projectSettings(imported.settings().settings()));
        if (readbackUnavailable) {
            output.put("readbackUnavailable", true);
        } else {
            output.put("state", state);
        }
        return envelope(Collections.unmodifiableMap(output));
    }

    static MotionSyncSettings.Mapping parseMapping(final Object raw) {
        final Map<String, Object> mMap = asMap(raw, "mapping");
        final MotionSyncSettings.SyncType syncType = MotionSyncSettings.SyncType.valueOf(
                McpToolArgParsers.optionalRawString(mMap, "syncType", MAX_ID_LENGTH, "CRI"));
        final MotionSyncSettings.UseCaseType useCase = MotionSyncSettings.UseCaseType.valueOf(
                McpToolArgParsers.optionalRawString(mMap, "useCase", MAX_ID_LENGTH, "MOUTH"));
        final List<MotionSyncSettings.CubismParameter> cubismParams =
                parseCubismParameters(mMap.get("cubismParameters"));
        final List<MotionSyncSettings.AudioParameter> audioParams = parseAudioParameters(mMap.get("audioParameters"));
        final Map<String, MotionSyncSettings.MappingItem> mappingItems = parseMappingItems(mMap.get("mappingItems"));
        return new MotionSyncSettings.Mapping(syncType, useCase, cubismParams, audioParams, mappingItems);
    }

    static List<String> parseStringList(final Object raw, final String name) {
        if (!(raw instanceof List<?> list) || list.size() > MAX_ITEMS) {
            throw new IllegalArgumentException(name + " must be an array up to " + MAX_ITEMS + " entries");
        }
        final List<String> out = new ArrayList<>(list.size());
        for (final Object item : list) {
            if (!(item instanceof String text) || text.isBlank() || text.length() > MAX_ID_LENGTH) {
                throw new IllegalArgumentException(name + " entries must be non-blank strings");
            }
            out.add(text);
        }
        return out;
    }

    static List<Map<String, Object>> projectPresets(final List<MotionSyncService.PresetEntry> presets) {
        final List<Map<String, Object>> rows = new ArrayList<>(presets.size());
        for (final MotionSyncService.PresetEntry entry : presets) {
            rows.add(projectPreset(entry));
        }
        return Collections.unmodifiableList(rows);
    }

    static Map<String, Object> projectPreset(final MotionSyncService.PresetEntry entry) {
        final Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", entry.id());
        map.put("name", entry.name());
        map.put("guid", entry.guid());
        map.put("builtIn", entry.builtIn());
        return Collections.unmodifiableMap(map);
    }

    static Map<String, Object> projectOwState(
            final String operation, final String undoEnvelope, final MotionSyncService.OwAudioPreviewState state) {
        final Map<String, Object> output = new LinkedHashMap<>();
        output.put("ok", true);
        output.put("operation", operation);
        if (undoEnvelope != null) {
            output.put("undoEnvelope", undoEnvelope);
        }
        output.put("available", state.available());
        output.put("viewerOpen", state.viewerOpen());
        output.put("audioLoaded", state.audioLoaded());
        output.put("audioFileName", state.audioFileName());
        output.put("playing", state.playing());
        output.put("repeat", state.repeat());
        output.put("positionMicroSec", state.positionMicroSec());
        output.put("selectedSettingId", state.selectedSettingId());
        output.put("analyzedResultSupported", state.analyzedResultSupported());
        output.put("capabilityNote", state.capabilityNote());
        state.analyzedResult().ifPresent(res -> output.put("analyzedResult", projectAnalyzedResult(res)));
        return Collections.unmodifiableMap(output);
    }

    static Map<String, Object> projectAnalyzedResult(final MotionSyncService.OwAnalyzedResult result) {
        final List<Map<String, Object>> samples =
                new ArrayList<>(result.samples().size());
        for (final MotionSyncService.OwAnalyzedFrameSample sample : result.samples()) {
            samples.add(linked(
                    entry("frameIndex", sample.frameIndex()), entry("parameterValues", sample.parameterValues())));
        }
        return linked(
                entry("frameCount", result.frameCount()),
                entry("empty", result.empty()),
                entry("parameterIds", result.parameterIds()),
                entry("samples", Collections.unmodifiableList(samples)));
    }

    private static final int MAX_MCP_PCM_SAMPLES = 4_000_000;

    static HeadlessAnalyzeInputs parseHeadlessAnalyzeInputs(final Map<String, Object> args) {
        final String rawGrant = McpToolArgParsers.optionalRawString(args, "audioGrantId", MAX_ID_LENGTH, "");
        final Optional<String> audioGrantId = rawGrant.isBlank() ? Optional.empty() : Optional.of(rawGrant);
        final Optional<MotionSyncService.PcmAudioBuffer> pcmAudio;
        if (args.containsKey("pcmSamples") && args.get("pcmSamples") != null) {
            final float[] samples = parsePcmSamples(args.get("pcmSamples"));
            final int sampleRate = McpToolArgParsers.requiredInt(args, "sampleRate");
            pcmAudio = Optional.of(new MotionSyncService.PcmAudioBuffer(samples, sampleRate));
        } else {
            pcmAudio = Optional.empty();
        }
        if ((audioGrantId.isPresent() ? 1 : 0) + (pcmAudio.isPresent() ? 1 : 0) != 1) {
            throw new IllegalArgumentException(
                    "Exactly one of audioGrantId or pcmSamples (+ sampleRate) must be provided.");
        }

        final String rawSettingId = McpToolArgParsers.optionalRawString(args, "settingId", MAX_ID_LENGTH, "");
        final Optional<String> settingId = rawSettingId.isBlank() ? Optional.empty() : Optional.of(rawSettingId);
        final Optional<MotionSyncSettings.Setting> setting = args.containsKey("setting") && args.get("setting") != null
                ? Optional.of(parseSettings(List.of(args.get("setting"))).get(0))
                : Optional.empty();
        final Optional<MotionSyncSettings.Mapping> mapping = args.containsKey("mapping") && args.get("mapping") != null
                ? Optional.of(parseMapping(args.get("mapping")))
                : Optional.empty();

        final double framesPerSecond = args.containsKey("framesPerSecond")
                ? McpToolArgParsers.requiredDouble(args, "framesPerSecond")
                : MotionSyncService.HeadlessAnalysisRequest.DEFAULT_FRAMES_PER_SECOND;
        final int startFrame = args.containsKey("startFrame") ? McpToolArgParsers.requiredInt(args, "startFrame") : 0;
        final Optional<Integer> endFrame = args.containsKey("endFrame") && args.get("endFrame") != null
                ? Optional.of(McpToolArgParsers.requiredInt(args, "endFrame"))
                : Optional.empty();
        final int frameStep = args.containsKey("frameStep") ? McpToolArgParsers.requiredInt(args, "frameStep") : 1;
        final float audioLevelEffectRatio = args.containsKey("audioLevelEffectRatio")
                ? McpToolArgParsers.requiredFloat(args, "audioLevelEffectRatio")
                : MotionSyncService.HeadlessAnalysisRequest.DEFAULT_AUDIO_LEVEL_EFFECT_RATIO;

        return new HeadlessAnalyzeInputs(
                audioGrantId,
                pcmAudio,
                settingId,
                setting,
                mapping,
                framesPerSecond,
                startFrame,
                endFrame,
                frameStep,
                audioLevelEffectRatio);
    }

    private static float[] parsePcmSamples(final Object raw) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            throw new IllegalArgumentException("pcmSamples must be a non-empty array of numbers.");
        }
        if (list.size() > MAX_MCP_PCM_SAMPLES) {
            throw new IllegalArgumentException("pcmSamples exceeds maximum length " + MAX_MCP_PCM_SAMPLES);
        }
        final float[] samples = new float[list.size()];
        for (int i = 0; i < list.size(); i++) {
            final Object item = list.get(i);
            if (!(item instanceof Number num)) {
                throw new IllegalArgumentException("pcmSamples[" + i + "] must be a finite number.");
            }
            final float v = num.floatValue();
            if (!Float.isFinite(v)) {
                throw new IllegalArgumentException("pcmSamples[" + i + "] must be finite.");
            }
            samples[i] = v;
        }
        return samples;
    }

    static Map<String, Object> projectHeadlessEngineInfo(
            final String operation, final MotionSyncService.HeadlessEngineInfo info) {
        final Map<String, Object> output = new LinkedHashMap<>();
        output.put("ok", true);
        output.put("operation", operation);
        output.put("available", info.available());
        output.put("engineName", info.engineName());
        output.put("engineType", info.engineType());
        info.engineVersion().ifPresent(v -> output.put("engineVersion", projectEngineVersion(v)));
        output.put("engineLoaded", info.engineLoaded());
        output.put("capabilityNote", info.capabilityNote());
        return Collections.unmodifiableMap(output);
    }

    static Map<String, Object> projectHeadlessAnalysisResult(
            final String operation, final MotionSyncService.HeadlessAnalysisResult result) {
        final Map<String, Object> output = new LinkedHashMap<>();
        output.put("ok", true);
        output.put("operation", operation);
        output.put("available", result.available());
        result.engineVersion().ifPresent(v -> output.put("engineVersion", projectEngineVersion(v)));
        output.put("sampleRate", result.sampleRate());
        output.put("bitDepth", result.bitDepth());
        output.put("framesPerSecond", result.framesPerSecond());
        output.put("totalFrameCount", result.totalFrameCount());
        output.put("startFrame", result.startFrame());
        output.put("frameStep", result.frameStep());
        output.put("parameterIds", result.parameterIds());
        final List<Map<String, Object>> frames = new ArrayList<>(result.frames().size());
        for (final MotionSyncService.AnalyzedFrame frame : result.frames()) {
            frames.add(
                    linked(entry("frameIndex", frame.frameIndex()), entry("parameterValues", frame.parameterValues())));
        }
        output.put("frames", Collections.unmodifiableList(frames));
        output.put("capabilityNote", result.capabilityNote());
        return Collections.unmodifiableMap(output);
    }

    private static Map<String, Object> projectEngineVersion(final MotionSyncService.EngineVersion version) {
        return linked(
                entry("major", version.major()),
                entry("minor", version.minor()),
                entry("patch", version.patch()),
                entry("versionNumber", version.versionNumber()),
                entry("displayString", version.displayString()));
    }

    static Map<String, Object> analyzeHeadless(
            final Map<String, Object> args,
            final Supplier<MotionSyncService> motionSyncSupplier,
            final Function<String, byte[]> authorizedWavReader) {
        try {
            McpRequestRegistry.throwIfCancelled();
            if (!ANALYZE_HEADLESS_KEYS.containsAll(args.keySet())) {
                throw new IllegalArgumentException("Unknown argument in motion_sync.analyze_headless");
            }
            final String operation = requiredText(args, "operation");
            if (!McpMotionSyncDomain.HEADLESS_OPERATIONS.contains(operation)) {
                throw new IllegalArgumentException(
                        "operation must be one of " + String.join(", ", McpMotionSyncDomain.HEADLESS_OPERATIONS));
            }
            final MotionSyncService service = motionSyncSupplier.get();
            if (McpMotionSyncDomain.OP_HEADLESS_ENGINE_INFO.equals(operation)) {
                final MotionSyncService.HeadlessEngineInfo info = service.headlessEngineInfo();
                return envelope(projectHeadlessEngineInfo(operation, info));
            }
            final HeadlessAnalyzeInputs inputs = parseHeadlessAnalyzeInputs(args);
            final MotionSyncService.HeadlessAnalysisResult result;
            if (inputs.audioGrantId().isPresent()) {
                final byte[] wavBytes =
                        authorizedWavReader.apply(inputs.audioGrantId().get());
                try {
                    result = PluginAtomicFiles.withTempFile(
                            "turboism-headless-motionsync-", ".wav", wavBytes, stagedAudio -> {
                                final MotionSyncService.HeadlessAnalysisRequest request =
                                        new MotionSyncService.HeadlessAnalysisRequest(
                                                Optional.of(stagedAudio),
                                                Optional.empty(),
                                                Optional.empty(),
                                                inputs.settingId(),
                                                inputs.setting(),
                                                inputs.mapping(),
                                                inputs.framesPerSecond(),
                                                inputs.startFrame(),
                                                inputs.endFrame(),
                                                inputs.frameStep(),
                                                inputs.audioLevelEffectRatio());
                                return service.analyzeAudioHeadless(request);
                            });
                } catch (IOException io) {
                    throw new IllegalStateException(
                            "Failed to stage authorized WAV audio for headless MotionSync analysis", io);
                }
            } else {
                final MotionSyncService.HeadlessAnalysisRequest request = new MotionSyncService.HeadlessAnalysisRequest(
                        Optional.empty(),
                        Optional.empty(),
                        inputs.pcmAudio(),
                        inputs.settingId(),
                        inputs.setting(),
                        inputs.mapping(),
                        inputs.framesPerSecond(),
                        inputs.startFrame(),
                        inputs.endFrame(),
                        inputs.frameStep(),
                        inputs.audioLevelEffectRatio());
                result = service.analyzeAudioHeadless(request);
            }
            return envelope(projectHeadlessAnalysisResult(operation, result));
        } catch (RuntimeException failure) {
            return unsupportedError(failure);
        }
    }

    record HeadlessAnalyzeInputs(
            Optional<String> audioGrantId,
            Optional<MotionSyncService.PcmAudioBuffer> pcmAudio,
            Optional<String> settingId,
            Optional<MotionSyncSettings.Setting> setting,
            Optional<MotionSyncSettings.Mapping> mapping,
            double framesPerSecond,
            int startFrame,
            Optional<Integer> endFrame,
            int frameStep,
            float audioLevelEffectRatio) {}
}
