package dev.turboism.plugin.mcp.domain.animation;

import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.APPLY;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.ARG_AUTO_BOOST_OUTPUT;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.ARG_ENABLED;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.ARG_GRAVITY_X;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.ARG_GRAVITY_Y;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.ARG_GROUPS;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.ARG_GROUP_ID;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.ARG_GROUP_IDS;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.ARG_INCLUDE_CURSOR_TRACKING;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.ARG_INCLUDE_PLAYLISTS;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.ARG_INCLUDE_PRESETS;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.ARG_INCLUDE_WINDOW_STATE;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.ARG_INPUTS;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.ARG_INPUT_PRESET;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.ARG_MODE;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.ARG_NEW_GROUP_ID;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.ARG_NEW_GROUP_NAME;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.ARG_NORMALIZATION;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.ARG_ORDERED_GROUP_IDS;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.ARG_OUTPUTS;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.ARG_PENDULUM_PRESET;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.ARG_SETTING_FPS;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.ARG_SOURCE_GROUP_ID;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.ARG_VERTICES;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.ARG_WIND_X;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.ARG_WIND_Y;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.MAX_BINDINGS;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.MAX_FPS;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.MAX_GROUPS;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.MAX_ID_LENGTH;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.MAX_VERTICES;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.MIN_FPS;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.MODES;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.OUT_CURSOR_TRACKING;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.OUT_OUTPUT_ADJUSTMENTS;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.OUT_PLAYLISTS;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.OUT_PRESETS;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.OUT_WINDOW_STATE;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.READ;
import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsDomain.SOURCE_TYPES;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import java.util.List;
import java.util.Map;

/**
 * JSON schema definitions and tool descriptors for {@link McpPhysicsDomain}.
 */
final class McpPhysicsSchemas {

    private McpPhysicsSchemas() {}

    static Map<String, Object> toolDefinition(
            final String name,
            final String title,
            final String description,
            final Map<String, Object> inputSchema,
            final boolean readOnly,
            final boolean idempotent) {
        return linked(
                entry("name", name),
                entry("title", title),
                entry("description", description),
                entry("inputSchema", inputSchema),
                entry("outputSchema", outputSchema()),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint",
                                readOnly,
                                "destructiveHint",
                                false,
                                "idempotentHint",
                                idempotent,
                                "openWorldHint",
                                false)));
    }

    static Map<String, Object> outputSchema() {
        final Map<String, Object> okOut = linked(
                entry("type", "object"),
                entry("properties", properties(entry("ok", constant(true)))),
                entry("required", List.of("ok")),
                entry("additionalProperties", true));
        final Map<String, Object> errOut = object(
                properties(entry("ok", constant(false)), entry("error", text(128)), entry("message", stringSchema())),
                List.of("ok", "error", "message"));
        return oneOf(okOut, errOut);
    }

    static Map<String, Object> physicsOutputSchema() {
        final Map<String, Object> inputBindingOut = object(
                properties(
                        entry("parameterId", stringSchema()),
                        entry("type", stringSchema()),
                        entry("weight", numberSchema()),
                        entry("reverse", booleanSchema()),
                        entry("angleScale", numberSchema()),
                        entry("translationScaleX", numberSchema()),
                        entry("translationScaleY", numberSchema())),
                List.of("parameterId"));
        final Map<String, Object> outputBindingOut = object(
                properties(
                        entry("parameterId", stringSchema()),
                        entry("vertexIndex", nonNegativeInteger()),
                        entry("type", stringSchema()),
                        entry("weight", numberSchema()),
                        entry("scale", numberSchema()),
                        entry("reverse", booleanSchema()),
                        entry("angleScale", numberSchema()),
                        entry("translationScaleX", numberSchema()),
                        entry("translationScaleY", numberSchema())),
                List.of("parameterId"));
        final Map<String, Object> groupOut = object(
                properties(
                        entry("id", stringSchema()),
                        entry("name", stringSchema()),
                        entry("enabled", booleanSchema()),
                        entry("totalAngle", numberSchema()),
                        entry("inputCount", nonNegativeInteger()),
                        entry("outputCount", nonNegativeInteger()),
                        entry("vertexCount", nonNegativeInteger()),
                        entry("normalization", normalizationSchema()),
                        entry("inputs", array(inputBindingOut)),
                        entry("outputs", array(outputBindingOut)),
                        entry("vertices", array(vertexSchema()))),
                List.of(
                        "id",
                        "name",
                        "enabled",
                        "totalAngle",
                        "inputCount",
                        "outputCount",
                        "vertexCount",
                        "normalization",
                        "inputs",
                        "outputs",
                        "vertices"));
        final Map<String, Object> rangeOut = object(
                properties(
                        entry("min", numberSchema()), entry("default", numberSchema()), entry("max", numberSchema())),
                List.of("min", "default", "max"));
        final Map<String, Object> presetInputOut = object(
                properties(
                        entry("parameterId", stringSchema()),
                        entry("type", stringSchema()),
                        entry("weight", numberSchema()),
                        entry("reverse", booleanSchema())),
                List.of("parameterId", "type", "weight", "reverse"));
        final Map<String, Object> presetVertexOut = object(
                properties(
                        entry("index", nonNegativeInteger()),
                        entry("x", numberSchema()),
                        entry("y", numberSchema()),
                        entry("mobility", numberSchema()),
                        entry("delay", numberSchema()),
                        entry("acceleration", numberSchema()),
                        entry("length", numberSchema())),
                List.of("index", "x", "y", "mobility", "delay", "acceleration", "length"));
        final Map<String, Object> presetOut = object(
                properties(
                        entry("key", stringSchema()),
                        entry("name", stringSchema()),
                        entry("displayName", nullableString()),
                        entry("aliasName", nullableString()),
                        entry("kind", nullableString()),
                        entry("builtIn", booleanSchema()),
                        entry("positionNormalization", nullable(rangeOut)),
                        entry("angleNormalization", nullable(rangeOut)),
                        entry("inputs", array(presetInputOut)),
                        entry("vertices", array(presetVertexOut))),
                List.of("key", "name", "builtIn", "inputs", "vertices"));
        final Map<String, Object> presetsCatalogOut = object(
                properties(
                        entry("available", booleanSchema()),
                        entry("inputPresets", array(presetOut)),
                        entry("pendulumPresets", array(presetOut))),
                List.of("available", "inputPresets", "pendulumPresets"));
        final Map<String, Object> windowStateOut = object(
                properties(
                        entry("available", booleanSchema()),
                        entry("open", booleanSchema()),
                        entry("activeTab", nullableString()),
                        entry("selectedGroupId", nullableString()),
                        entry("physicsEnabled", booleanSchema()),
                        entry("cursorTrackingEnabled", booleanSchema()),
                        entry("autoBlinkEnabled", booleanSchema()),
                        entry("breathEnabled", booleanSchema()),
                        entry("hitAreaVisible", booleanSchema()),
                        entry("physicsLogEnabled", booleanSchema()),
                        entry("angleInterpolationEnabled", booleanSchema()),
                        entry("autoUpdateMaxOutput", booleanSchema()),
                        entry("calculationFps", nullableNonNegativeInteger()),
                        entry("previewZoom", numberSchema()),
                        entry("previewMode", nullableString()),
                        entry("playing", booleanSchema()),
                        entry("loopEnabled", booleanSchema()),
                        entry("shuffleEnabled", booleanSchema()),
                        entry("fadeType", nullableString()),
                        entry("fadeDurationMs", nonNegativeInteger()),
                        entry("intervalMs", nonNegativeInteger()),
                        entry("selectedPlaylistId", nullableString()),
                        entry("selectedSceneItem", nullableString())),
                List.of("available", "open"));
        final Map<String, Object> playlistItemOut = object(
                properties(
                        entry("id", stringSchema()),
                        entry("name", stringSchema()),
                        entry("kind", stringSchema()),
                        entry("durationSeconds", numberSchema())),
                List.of("id", "name", "kind", "durationSeconds"));
        final Map<String, Object> playlistEntryOut = object(
                properties(
                        entry("id", stringSchema()),
                        entry("name", stringSchema()),
                        entry("items", array(playlistItemOut))),
                List.of("id", "name", "items"));
        final Map<String, Object> playlistsOut = object(
                properties(
                        entry("available", booleanSchema()),
                        entry("animationLinked", booleanSchema()),
                        entry("selectedPlaylistId", nullableString()),
                        entry("selectedSceneGroupId", nullableString()),
                        entry("playlists", array(playlistEntryOut)),
                        entry("sceneGroups", array(playlistEntryOut))),
                List.of("available", "animationLinked", "playlists", "sceneGroups"));
        final Map<String, Object> cursorBindingOut = object(
                properties(
                        entry("parameterId", stringSchema()),
                        entry("axis", nullableString()),
                        entry("weight", numberSchema())),
                List.of("parameterId", "weight"));
        final Map<String, Object> outputAdjustmentOut = object(
                properties(
                        entry("groupId", stringSchema()),
                        entry("parameterId", stringSchema()),
                        entry("vertexIndex", nonNegativeInteger()),
                        entry("type", stringSchema()),
                        entry("previousScale", numberSchema()),
                        entry("newScale", numberSchema()),
                        entry("measuredMaxOutputPercent", numberSchema()),
                        entry("adjusted", booleanSchema())),
                List.of(
                        "groupId",
                        "parameterId",
                        "vertexIndex",
                        "type",
                        "previousScale",
                        "newScale",
                        "measuredMaxOutputPercent",
                        "adjusted"));
        final Map<String, Object> okOut = object(
                properties(
                        entry("ok", constant(true)),
                        entry("state", authoringState()),
                        entry("gravityX", numberSchema()),
                        entry("gravityY", numberSchema()),
                        entry("windX", numberSchema()),
                        entry("windY", numberSchema()),
                        entry("settingFps", nullableNonNegativeInteger()),
                        entry("groupCount", nonNegativeInteger()),
                        entry("groups", array(groupOut)),
                        entry(OUT_CURSOR_TRACKING, array(cursorBindingOut)),
                        entry(OUT_WINDOW_STATE, windowStateOut),
                        entry(OUT_PRESETS, presetsCatalogOut),
                        entry(OUT_PLAYLISTS, playlistsOut),
                        entry(OUT_OUTPUT_ADJUSTMENTS, array(outputAdjustmentOut)),
                        entry("cleanedCount", nonNegativeInteger())),
                List.of("ok", "state", "gravityX", "gravityY", "windX", "windY", "groupCount", "groups"));
        final Map<String, Object> errOut = object(
                properties(entry("ok", constant(false)), entry("error", text(128)), entry("message", stringSchema())),
                List.of("ok", "error", "message"));
        return oneOf(okOut, errOut);
    }

    static Map<String, Object> normalizationSchema() {
        return object(
                properties(
                        entry("positionMin", numberSchema()),
                        entry("positionDefault", numberSchema()),
                        entry("positionMax", numberSchema()),
                        entry("angleMin", numberSchema()),
                        entry("angleDefault", numberSchema()),
                        entry("angleMax", numberSchema())),
                List.of());
    }

    static Map<String, Object> inputBindingSchema() {
        return object(
                properties(
                        entry("parameterId", text(MAX_ID_LENGTH)),
                        entry("type", enumSchema(SOURCE_TYPES)),
                        entry("weight", numberSchema()),
                        entry("reverse", booleanSchema()),
                        entry("angleScale", numberSchema()),
                        entry("translationScaleX", numberSchema()),
                        entry("translationScaleY", numberSchema())),
                List.of("parameterId"));
    }

    static Map<String, Object> outputBindingSchema() {
        return object(
                properties(
                        entry("parameterId", text(MAX_ID_LENGTH)),
                        entry("vertexIndex", Map.of("type", "integer", "minimum", 0, "maximum", MAX_VERTICES - 1)),
                        entry("type", enumSchema(SOURCE_TYPES)),
                        entry("weight", numberSchema()),
                        entry("scale", numberSchema()),
                        entry("reverse", booleanSchema()),
                        entry("angleScale", numberSchema()),
                        entry("translationScaleX", numberSchema()),
                        entry("translationScaleY", numberSchema())),
                List.of("parameterId"));
    }

    static Map<String, Object> vertexSchema() {
        return object(
                properties(
                        entry("x", numberSchema()),
                        entry("y", numberSchema()),
                        entry("mobility", numberSchema()),
                        entry("delay", numberSchema()),
                        entry("acceleration", numberSchema()),
                        entry("length", Map.of("type", "number", "minimum", 0)),
                        entry("radius", Map.of("type", "number", "minimum", 0))),
                List.of());
    }

    static Map<String, Object> groupSchema() {
        return object(
                properties(
                        entry("id", text(MAX_ID_LENGTH)),
                        entry("name", text(MAX_ID_LENGTH)),
                        entry("enabled", booleanSchema()),
                        entry(ARG_INPUT_PRESET, text(MAX_ID_LENGTH)),
                        entry(ARG_PENDULUM_PRESET, text(MAX_ID_LENGTH)),
                        entry(ARG_NORMALIZATION, normalizationSchema()),
                        entry(ARG_INPUTS, boundedArray(inputBindingSchema(), MAX_BINDINGS)),
                        entry(ARG_OUTPUTS, boundedArray(outputBindingSchema(), MAX_BINDINGS)),
                        entry(ARG_VERTICES, array(vertexSchema(), 2, MAX_VERTICES))),
                List.of("id"));
    }

    static Map<String, Object> readDefinition() {
        return linked(
                entry("name", READ),
                entry("title", "Read physics settings"),
                entry(
                        "description",
                        "Reads active Cubism physics settings. Pendulum vertices expose length (segment length, "
                                + "above 0 for moving nodes with index 1 and higher) and radius. Outputs expose scale "
                                + "(Cubism Scale column; the default 1.0 is usually too small, so calibrate with "
                                + "boost_output or autoBoostOutput), weight (influence percent, 100 normal), "
                                + "angleScale, translationScaleX, translationScaleY, reverse, and vertexIndex. "
                                + "Optional flags add cursor tracking, simulator window state, presets, and playlists."),
                entry(
                        "inputSchema",
                        object(
                                properties(
                                        entry(ARG_INCLUDE_CURSOR_TRACKING, booleanSchema()),
                                        entry(ARG_INCLUDE_WINDOW_STATE, booleanSchema()),
                                        entry(ARG_INCLUDE_PRESETS, booleanSchema()),
                                        entry(ARG_INCLUDE_PLAYLISTS, booleanSchema())),
                                List.of())),
                entry("outputSchema", physicsOutputSchema()),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", true,
                                "destructiveHint", false,
                                "idempotentHint", true,
                                "openWorldHint", false)));
    }

    static Map<String, Object> applyDefinition() {
        return linked(
                entry("name", APPLY),
                entry("title", "Apply physics pendulum settings"),
                entry(
                        "description",
                        "Maintains Cubism physics groups in one native write: upsert (default), replace, delete, "
                                + "duplicate, reorder, set_enabled, separate_groups, clean_invalid, reset_fps, and "
                                + "reset_parameters. Groups accept inputPreset and pendulumPreset names, explicit "
                                + "inputs and vertices (length > 0 for moving nodes), output scale (Cubism Scale "
                                + "column) and weight (influence percent). autoBoostOutput runs Cubism's Increase "
                                + "Output calibration on affected groups."),
                entry(
                        "inputSchema",
                        object(
                                properties(
                                        entry(ARG_MODE, enumSchema(MODES)),
                                        entry(ARG_GRAVITY_X, numberSchema()),
                                        entry(ARG_GRAVITY_Y, numberSchema()),
                                        entry(ARG_WIND_X, numberSchema()),
                                        entry(ARG_WIND_Y, numberSchema()),
                                        entry(ARG_SETTING_FPS, nullable(integer(MIN_FPS, MAX_FPS))),
                                        entry(ARG_GROUPS, boundedArray(groupSchema(), MAX_GROUPS)),
                                        entry(ARG_GROUP_IDS, boundedArray(text(MAX_ID_LENGTH), MAX_GROUPS)),
                                        entry(ARG_GROUP_ID, text(MAX_ID_LENGTH)),
                                        entry(ARG_SOURCE_GROUP_ID, text(MAX_ID_LENGTH)),
                                        entry(ARG_NEW_GROUP_ID, text(MAX_ID_LENGTH)),
                                        entry(ARG_NEW_GROUP_NAME, text(MAX_ID_LENGTH)),
                                        entry(ARG_ORDERED_GROUP_IDS, boundedArray(text(MAX_ID_LENGTH), MAX_GROUPS)),
                                        entry(ARG_ENABLED, booleanSchema()),
                                        entry(ARG_AUTO_BOOST_OUTPUT, booleanSchema())),
                                List.of())),
                entry("outputSchema", physicsOutputSchema()),
                entry(
                        "annotations",
                        Map.of(
                                "readOnlyHint", false,
                                "destructiveHint", false,
                                "idempotentHint", true,
                                "openWorldHint", false)));
    }
}
