package dev.turboism.plugin.mcp.domain.session;

import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.immutableMap;

import dev.turboism.sdk.cubism.command.EditorFadeSettingRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorReflectFadeRequest;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Schema builders and argument parsers for {@code fade_setting} and {@code reflect_fade} MCP
 * parameterized commands.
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
}
