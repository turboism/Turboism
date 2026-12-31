package dev.turboism.plugin.mcp.domain.session;

import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.immutableMap;

import dev.turboism.sdk.cubism.command.EditorFadeSettingRequest;
import dev.turboism.sdk.cubism.command.EditorLipSyncRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorReflectFadeRequest;
import dev.turboism.sdk.cubism.model.AnimationLipSyncEffect;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * Schema builders and argument parsers for animation effect MCP parameterized commands
 * ({@code fade_setting}, {@code reflect_fade}, and {@code lipsync}).
 */
final class McpFadeCommandContracts {

    private McpFadeCommandContracts() {}

    static McpParameterizedCommandRegistry.Contract fadeSettingContract() {
        return new McpParameterizedCommandRegistry.Contract(
                "fade_setting",
                EditorParameterizedCommand.FADE_SETTING,
                EditorFadeSettingRequest.class,
                List.of("fadeInMillis", "fadeOutMillis", "scope"),
                McpParameterizedCommandRegistry.objectSchema(
                        immutableMap(
                                entry("kind", McpParameterizedCommandRegistry.constantSchema("fade_setting")),
                                entry(
                                        "fadeInMillis",
                                        McpParameterizedCommandRegistry.integerSchema(
                                                "Fade-in duration in ms (-1 to inherit/clear).", -1, 600_000)),
                                entry(
                                        "fadeOutMillis",
                                        McpParameterizedCommandRegistry.integerSchema(
                                                "Fade-out duration in ms (-1 to inherit/clear).", -1, 600_000)),
                                entry(
                                        "scope",
                                        immutableMap(
                                                entry("type", "string"),
                                                entry("description", "Optional fade target scope (defaults to SCENE)."),
                                                entry(
                                                        "enum",
                                                        List.of(
                                                                EditorFadeSettingRequest.FadeScope.SCENE.name(),
                                                                EditorFadeSettingRequest.FadeScope.SELECTED_PARAMETERS
                                                                        .name(),
                                                                EditorFadeSettingRequest.FadeScope.ALL_TRACK_PARAMETERS
                                                                        .name()))))),
                        List.of("kind", "fadeInMillis", "fadeOutMillis")),
                arguments -> new EditorFadeSettingRequest(
                        McpHistoryCommandDomain.requiredInteger(arguments, "fadeInMillis"),
                        McpHistoryCommandDomain.requiredInteger(arguments, "fadeOutMillis"),
                        optionalFadeScope(arguments, "scope")));
    }

    static McpParameterizedCommandRegistry.Contract reflectFadeContract() {
        return new McpParameterizedCommandRegistry.Contract(
                "reflect_fade",
                EditorParameterizedCommand.REFLECT_FADE,
                EditorReflectFadeRequest.class,
                List.of("applyFadeIn", "applyFadeOut", "sourceModelTrackName", "targetSceneNames"),
                McpParameterizedCommandRegistry.objectSchema(
                        immutableMap(
                                entry("kind", McpParameterizedCommandRegistry.constantSchema("reflect_fade")),
                                entry("applyFadeIn", McpParameterizedCommandRegistry.booleanSchema()),
                                entry("applyFadeOut", McpParameterizedCommandRegistry.booleanSchema()),
                                entry(
                                        "sourceModelTrackName",
                                        McpParameterizedCommandRegistry.stringSchema(
                                                "Optional source Live2D model track name (defaults to single selected model track).",
                                                1,
                                                McpParameterizedCommandRegistry.MAX_ARGUMENT_STRING_LENGTH)),
                                entry(
                                        "targetSceneNames",
                                        McpParameterizedCommandRegistry.stringArraySchema(
                                                "Optional target scene names (empty/omitted reflects to all other scenes)."))),
                        List.of("kind", "applyFadeIn", "applyFadeOut")),
                arguments -> new EditorReflectFadeRequest(
                        McpHistoryCommandDomain.requiredBoolean(arguments, "applyFadeIn"),
                        McpHistoryCommandDomain.requiredBoolean(arguments, "applyFadeOut"),
                        optionalTrimmedString(arguments, "sourceModelTrackName"),
                        McpParameterizedCommandRegistry.optionalStringList(arguments, "targetSceneNames")));
    }

    private static EditorFadeSettingRequest.FadeScope optionalFadeScope(
            final Map<String, Object> arguments, final String key) {
        final Object value = arguments.get(key);
        if (value == null) {
            return EditorFadeSettingRequest.FadeScope.SCENE;
        }
        if (!(value instanceof String text) || text.isBlank()) {
            throw new McpHistoryCommandDomain.InputException(key + " must be a non-blank string");
        }
        try {
            return EditorFadeSettingRequest.FadeScope.valueOf(text.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new McpHistoryCommandDomain.InputException("unsupported " + key + ": " + text);
        }
    }

    private static Optional<String> optionalTrimmedString(final Map<String, Object> arguments, final String key) {
        final Object value = arguments.get(key);
        if (value == null) {
            return Optional.empty();
        }
        if (!(value instanceof String text)
                || text.isBlank()
                || text.length() > McpParameterizedCommandRegistry.MAX_ARGUMENT_STRING_LENGTH) {
            throw new McpHistoryCommandDomain.InputException(key + " must be a non-blank string");
        }
        return Optional.of(text.trim());
    }

    static McpParameterizedCommandRegistry.Contract lipSyncContract() {
        return new McpParameterizedCommandRegistry.Contract(
                "lipsync",
                EditorParameterizedCommand.LIPSYNC,
                EditorLipSyncRequest.class,
                List.of(
                        "modelTrackName",
                        "invert",
                        "relative",
                        "parameterIds",
                        "soundTrackName",
                        "effectLevel",
                        "lipSyncBase",
                        "lipSyncScale",
                        "soundLevel",
                        "targetFrame",
                        "bakeAudioKeyframes",
                        "bakeStartFrame",
                        "bakeEndFrame",
                        "bakeFrameStep",
                        "volumeType",
                        "fitCurve"),
                McpParameterizedCommandRegistry.objectSchema(
                        immutableMap(
                                entry("kind", McpParameterizedCommandRegistry.constantSchema("lipsync")),
                                entry(
                                        "modelTrackName",
                                        McpParameterizedCommandRegistry.stringSchema(
                                                "Model track name.",
                                                1,
                                                McpParameterizedCommandRegistry.MAX_ARGUMENT_STRING_LENGTH)),
                                entry("invert", McpParameterizedCommandRegistry.booleanSchema()),
                                entry("relative", McpParameterizedCommandRegistry.booleanSchema()),
                                entry(
                                        "parameterIds",
                                        McpParameterizedCommandRegistry.stringArraySchema(
                                                "Optional Live2D parameter IDs to bind to the lip-sync effect.")),
                                entry(
                                        "soundTrackName",
                                        McpParameterizedCommandRegistry.stringSchema(
                                                "Optional sound or nested scene track name to bind via syncTrackGuid.",
                                                1,
                                                McpParameterizedCommandRegistry.MAX_ARGUMENT_STRING_LENGTH)),
                                entry("effectLevel", McpParameterizedCommandRegistry.numberSchema()),
                                entry("lipSyncBase", McpParameterizedCommandRegistry.numberSchema()),
                                entry("lipSyncScale", McpParameterizedCommandRegistry.numberSchema()),
                                entry("soundLevel", McpParameterizedCommandRegistry.numberSchema()),
                                entry(
                                        "targetFrame",
                                        McpParameterizedCommandRegistry.integerSchema(
                                                "Frame index for static lip-sync attribute writes.", 0, 1_000_000)),
                                entry("bakeAudioKeyframes", McpParameterizedCommandRegistry.booleanSchema()),
                                entry(
                                        "bakeStartFrame",
                                        McpParameterizedCommandRegistry.integerSchema(
                                                "Optional inclusive start frame for audio baking.", 0, 1_000_000)),
                                entry(
                                        "bakeEndFrame",
                                        McpParameterizedCommandRegistry.integerSchema(
                                                "Optional inclusive end frame for audio baking.", 0, 1_000_000)),
                                entry(
                                        "bakeFrameStep",
                                        McpParameterizedCommandRegistry.integerSchema(
                                                "Positive frame interval between baked audio keyframes (default 2).",
                                                1,
                                                10_000)),
                                entry(
                                        "volumeType",
                                        immutableMap(
                                                entry("type", "string"),
                                                entry("enum", List.of("TRACK_OUTPUT", "SOUND_SOURCE")),
                                                entry("description", "Optional LipSync audio volume sampling mode."))),
                                entry("fitCurve", McpParameterizedCommandRegistry.booleanSchema())),
                        List.of("kind", "modelTrackName", "invert", "relative")),
                McpFadeCommandContracts::parseLipSync);
    }

    private static EditorLipSyncRequest parseLipSync(final Map<String, Object> arguments) {
        final String modelTrackName = McpHistoryCommandDomain.requiredString(arguments, "modelTrackName");
        final boolean invert = McpHistoryCommandDomain.requiredBoolean(arguments, "invert");
        final boolean relative = McpHistoryCommandDomain.requiredBoolean(arguments, "relative");
        final List<String> parameterIds = McpParameterizedCommandRegistry.optionalStringList(arguments, "parameterIds");
        final Optional<String> soundTrackName =
                Optional.ofNullable(McpParameterizedCommandRegistry.optionalString(arguments, "soundTrackName"));
        final Optional<Double> effectLevel = optionalDouble(arguments, "effectLevel");
        final Optional<Double> lipSyncBase = optionalDouble(arguments, "lipSyncBase");
        final Optional<Double> lipSyncScale = optionalDouble(arguments, "lipSyncScale");
        final Optional<Double> soundLevel = optionalDouble(arguments, "soundLevel");
        final int targetFrame = McpParameterizedCommandRegistry.optionalInteger(arguments, "targetFrame")
                .orElse(0);
        final boolean bakeAudioKeyframes =
                McpParameterizedCommandRegistry.optionalBoolean(arguments, "bakeAudioKeyframes", false);
        final OptionalInt bakeStartFrame = optionalInt(arguments, "bakeStartFrame");
        final OptionalInt bakeEndFrame = optionalInt(arguments, "bakeEndFrame");
        final int bakeFrameStep = McpParameterizedCommandRegistry.optionalInteger(arguments, "bakeFrameStep")
                .orElse(EditorLipSyncRequest.DEFAULT_BAKE_FRAME_STEP);
        final Optional<AnimationLipSyncEffect.VolumeType> volumeType = Optional.ofNullable(
                        McpParameterizedCommandRegistry.optionalString(arguments, "volumeType"))
                .map(McpFadeCommandContracts::lipSyncVolumeType);
        final boolean fitCurve = McpParameterizedCommandRegistry.optionalBoolean(arguments, "fitCurve", true);
        return new EditorLipSyncRequest(
                modelTrackName,
                invert,
                relative,
                parameterIds,
                soundTrackName,
                effectLevel,
                lipSyncBase,
                lipSyncScale,
                soundLevel,
                targetFrame,
                bakeAudioKeyframes,
                bakeStartFrame,
                bakeEndFrame,
                bakeFrameStep,
                volumeType,
                fitCurve);
    }

    private static AnimationLipSyncEffect.VolumeType lipSyncVolumeType(final String raw) {
        try {
            return AnimationLipSyncEffect.VolumeType.valueOf(raw.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException failure) {
            throw new McpHistoryCommandDomain.InputException("volumeType must be TRACK_OUTPUT or SOUND_SOURCE");
        }
    }

    private static Optional<Double> optionalDouble(final Map<String, Object> arguments, final String key) {
        final Object value = arguments.get(key);
        if (value == null) {
            return Optional.empty();
        }
        if (!(value instanceof Number number)) {
            throw new McpHistoryCommandDomain.InputException(key + " must be a number");
        }
        final double result = number.doubleValue();
        if (!Double.isFinite(result)) {
            throw new McpHistoryCommandDomain.InputException(key + " must be finite");
        }
        return Optional.of(result);
    }

    private static OptionalInt optionalInt(final Map<String, Object> arguments, final String key) {
        final Optional<Integer> value = McpParameterizedCommandRegistry.optionalInteger(arguments, key);
        return value.isPresent() ? OptionalInt.of(value.get()) : OptionalInt.empty();
    }
}
