package dev.turboism.plugin.mcp.domain.animation;

import static dev.turboism.plugin.mcp.domain.animation.McpPhysicsSimulatorTools.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService.TransientSimulationRequest;
import java.util.List;
import java.util.Map;

/**
 * JSON schema definitions and tool descriptors for {@link McpPhysicsSimulatorTools}.
 */
final class McpPhysicsSimulatorSchemas {

    private McpPhysicsSimulatorSchemas() {}

    static Map<String, Object> definition(
            final String name,
            final String title,
            final String description,
            final Map<String, Object> inputSchema,
            final boolean idempotent) {
        return McpPhysicsDomain.toolDefinition(name, title, description, inputSchema, false, idempotent);
    }

    static Map<String, Object> presetsInputSchema() {
        return object(
                properties(
                        entry(ARG_ACTION, enumSchema(PRESET_ACTIONS)),
                        entry(ARG_KIND, enumSchema(PRESET_KINDS)),
                        entry(ARG_NAME, text(McpPhysicsDomain.MAX_ID_LENGTH)),
                        entry(ARG_NEW_NAME, text(McpPhysicsDomain.MAX_ID_LENGTH)),
                        entry(ARG_OVERWRITE, booleanSchema()),
                        entry(McpPhysicsDomain.ARG_NORMALIZATION, McpPhysicsDomain.normalizationSchema()),
                        entry(
                                McpPhysicsDomain.ARG_INPUTS,
                                boundedArray(McpPhysicsDomain.inputBindingSchema(), McpPhysicsDomain.MAX_BINDINGS)),
                        entry(
                                McpPhysicsDomain.ARG_VERTICES,
                                array(presetVertexSchema(), MIN_PRESET_VERTICES, McpPhysicsDomain.MAX_VERTICES)),
                        entry(McpPhysicsDomain.ARG_GROUP_ID, text(McpPhysicsDomain.MAX_ID_LENGTH)),
                        entry(ARG_GROUP_NAME, text(McpPhysicsDomain.MAX_ID_LENGTH)),
                        entry(McpPhysicsDomain.ARG_INPUT_PRESET, text(McpPhysicsDomain.MAX_ID_LENGTH)),
                        entry(McpPhysicsDomain.ARG_PENDULUM_PRESET, text(McpPhysicsDomain.MAX_ID_LENGTH)),
                        entry(ARG_CREATE_IF_MISSING, booleanSchema()),
                        entry(ARG_GRANT_ID, id()),
                        entry(ARG_XML_CONTENT, text(MAX_INLINE_XML_CHARS))),
                List.of(ARG_ACTION));
    }

    static Map<String, Object> simulateInputSchema() {
        return object(
                properties(
                        entry(ARG_ACTION, enumSchema(SIMULATE_ACTIONS)),
                        entry(
                                McpPhysicsDomain.ARG_GROUP_IDS,
                                boundedArray(text(McpPhysicsDomain.MAX_ID_LENGTH), McpPhysicsDomain.MAX_GROUPS)),
                        entry(ARG_STEPS_PER_SWEEP, integer(MIN_STEPS_PER_SWEEP, MAX_STEPS_PER_SWEEP)),
                        entry(
                                ARG_EXCITATION_AMPLITUDE,
                                Map.of(
                                        "type",
                                        "number",
                                        "minimum",
                                        MIN_EXCITATION_AMPLITUDE,
                                        "maximum",
                                        MAX_EXCITATION_AMPLITUDE)),
                        entry(ARG_APPLY_TO_LIVE_OUTPUTS, booleanSchema()),
                        entry(ARG_SIMULATE_BEFORE_ADJUST, booleanSchema()),
                        entry(
                                ARG_TARGET_PERCENT,
                                Map.of("type", "number", "minimum", MIN_TARGET_PERCENT, "maximum", MAX_TARGET_PERCENT)),
                        entry(
                                ARG_MAX_SCALE,
                                Map.of("type", "number", "minimum", MIN_MAX_SCALE, "maximum", MAX_MAX_SCALE)),
                        entry(ARG_AUTO_UPDATE_MAX_OUTPUT, booleanSchema()),
                        entry(ARG_INCLUDE_FPS, booleanSchema()),
                        entry(ARG_JSON_CONTENT, text(MAX_INLINE_JSON_CHARS)),
                        entry(ARG_GRANT_ID, id()),
                        entry(ARG_SCENARIOS, boundedArray(text(McpPhysicsDomain.MAX_ID_LENGTH), MAX_SCENARIOS)),
                        entry(ARG_WARMUP_FRAMES, integer(0, MAX_WARMUP_FRAMES)),
                        entry(ARG_EXCITATION_FRAMES, integer(1, MAX_PHASE_FRAMES)),
                        entry(ARG_DECAY_FRAMES, integer(1, MAX_PHASE_FRAMES)),
                        entry(
                                ARG_MAX_SATURATION_TIME_RATIO,
                                Map.of(
                                        "type",
                                        "number",
                                        "minimum",
                                        MIN_SATURATION_RATIO,
                                        "maximum",
                                        MAX_SATURATION_RATIO)),
                        entry(
                                ARG_MAX_RESIDUAL_AFTER_2S_PERCENT,
                                Map.of(
                                        "type",
                                        "number",
                                        "minimum",
                                        MIN_RESIDUAL_PERCENT,
                                        "maximum",
                                        MAX_RESIDUAL_PERCENT)),
                        entry(ARG_INCLUDE_TRACE, booleanSchema()),
                        entry(ARG_TRACE_SAMPLE_INTERVAL, integer(1, MAX_TRACE_SAMPLE_INTERVAL)),
                        entry(ARG_MAX_TOTAL_FRAMES, integer(1, TransientSimulationRequest.HARD_MAX_TOTAL_FRAMES))),
                List.of(ARG_ACTION));
    }

    static Map<String, Object> windowInputSchema() {
        return object(
                properties(
                        entry(ARG_ACTION, enumSchema(WINDOW_ACTIONS)),
                        entry(ARG_PHYSICS_ENABLED, booleanSchema()),
                        entry(ARG_CURSOR_TRACKING_ENABLED, booleanSchema()),
                        entry(ARG_AUTO_BLINK_ENABLED, booleanSchema()),
                        entry(ARG_BREATH_ENABLED, booleanSchema()),
                        entry(ARG_HIT_AREA_VISIBLE, booleanSchema()),
                        entry(ARG_PHYSICS_LOG_ENABLED, booleanSchema()),
                        entry(ARG_ANGLE_INTERPOLATION_ENABLED, booleanSchema()),
                        entry(ARG_AUTO_UPDATE_MAX_OUTPUT, booleanSchema()),
                        entry(ARG_ACTIVE_TAB, enumSchema(SIMULATOR_TABS)),
                        entry(ARG_SELECTED_GROUP_ID, text(McpPhysicsDomain.MAX_ID_LENGTH)),
                        entry(ARG_CALCULATION_FPS, integer(McpPhysicsDomain.MIN_FPS, McpPhysicsDomain.MAX_FPS)),
                        entry(ARG_PREVIEW_MODE, enumSchema(PREVIEW_MODES)),
                        entry(
                                ARG_PLAYBACK_ACTION,
                                enumSchema(
                                        "Transport action. Only none is supported: no mapped Cubism "
                                                + "5.0.00-5.3.05 host exposes a transport entry, so play, stop, "
                                                + "toggle_play, and next fail with ERR_UNSUPPORTED_ACTION before "
                                                + "any window mutation.",
                                        PLAYBACK_ACTIONS)),
                        entry(ARG_LOOP_ENABLED, booleanSchema()),
                        entry(ARG_SHUFFLE_ENABLED, booleanSchema()),
                        entry(ARG_FADE_TYPE, enumSchema(FADE_TYPES)),
                        entry(ARG_FADE_DURATION_MS, integer(MIN_FADE_DURATION_MS, MAX_FADE_DURATION_MS)),
                        entry(ARG_INTERVAL_MS, integer(MIN_INTERVAL_MS, MAX_INTERVAL_MS)),
                        entry(ARG_SELECTED_PLAYLIST_ID, text(McpPhysicsDomain.MAX_ID_LENGTH)),
                        entry(ARG_SELECTED_SCENE_ITEM, text(McpPhysicsDomain.MAX_ID_LENGTH)),
                        entry(ARG_TRIGGER_RANDOM_POSE, booleanSchema()),
                        entry(ARG_RESET_PARAMETERS, booleanSchema()),
                        entry(ARG_UNDO, booleanSchema()),
                        entry(ARG_REDO, booleanSchema()),
                        entry(ARG_COPY_OUTPUT_ROWS, booleanSchema()),
                        entry(ARG_PASTE_OUTPUT_ROWS, booleanSchema()),
                        entry(ARG_BINDINGS, boundedArray(cursorBindingSchema(), MAX_CURSOR_BINDINGS)),
                        entry(ARG_MUTATION, enumSchema(PLAYLIST_MUTATIONS)),
                        entry(ARG_TARGET_ID, text(McpPhysicsDomain.MAX_ID_LENGTH)),
                        entry(ARG_NAME, text(McpPhysicsDomain.MAX_ID_LENGTH)),
                        entry(ARG_NEW_NAME, text(McpPhysicsDomain.MAX_ID_LENGTH)),
                        entry(ARG_ITEM_ID, text(McpPhysicsDomain.MAX_ID_LENGTH)),
                        entry(ARG_ITEM_INDEX, integer(MIN_ITEM_INDEX, MAX_ITEM_INDEX)),
                        entry(ARG_BLEND_MODE, enumSchema(BLEND_MODES)),
                        entry(ARG_WEIGHT, numberSchema()),
                        entry(ARG_TARGET_INDEX, integer(MIN_ITEM_INDEX, MAX_ITEM_INDEX)),
                        entry(ARG_CURRENT_INDEX, integer(0, MAX_RANDOM_POSE_PRESET_INDEX)),
                        entry(ARG_PRESET_INDEX, integer(0, MAX_RANDOM_POSE_PRESET_INDEX)),
                        entry(ARG_PARAMETERS, boundedArray(randomPoseParameterSchema(), MAX_RANDOM_POSE_ENTRIES)),
                        entry(ARG_GROUPS, boundedArray(randomPoseGroupSchema(), MAX_RANDOM_POSE_ENTRIES))),
                List.of(ARG_ACTION));
    }

    private static Map<String, Object> randomPoseParameterSchema() {
        return object(
                properties(
                        entry("parameterId", text(McpPhysicsDomain.MAX_ID_LENGTH)), entry("enabled", booleanSchema())),
                List.of("parameterId"));
    }

    private static Map<String, Object> randomPoseGroupSchema() {
        return object(
                properties(entry("groupId", text(McpPhysicsDomain.MAX_ID_LENGTH)), entry("expanded", booleanSchema())),
                List.of("groupId"));
    }

    private static Map<String, Object> presetVertexSchema() {
        return object(
                properties(
                        entry("index", integer(MIN_PRESET_VERTICES, McpPhysicsDomain.MAX_VERTICES)),
                        entry("x", numberSchema()),
                        entry("y", numberSchema()),
                        entry("mobility", numberSchema()),
                        entry("delay", numberSchema()),
                        entry("acceleration", numberSchema()),
                        entry("length", Map.of("type", "number", "minimum", 0)),
                        entry("radius", Map.of("type", "number", "minimum", 0))),
                List.of());
    }

    private static Map<String, Object> cursorBindingSchema() {
        return object(
                properties(
                        entry("parameterId", text(McpPhysicsDomain.MAX_ID_LENGTH)),
                        entry("axis", enumSchema(CURSOR_AXES)),
                        entry("weight", numberSchema())),
                List.of("parameterId"));
    }
}
