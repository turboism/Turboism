package dev.turboism.plugin.mcp.domain.animation;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.plugin.mcp.domain.visual.McpRenderDomain;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Closed JSON Schema draft 2020-12 definitions for the read-only offline animation frame
 * evaluation and channel write tracing MCP tools.
 */
final class McpAnimationFrameSchemas {

    private static final List<String> CONTRIBUTION_REASONS = List.of(
            "applied",
            "overridden",
            "muted",
            "hidden",
            "filtered_out",
            "zero_weight",
            "inactive_attribute",
            "out_of_range",
            "unsupported_dynamic_effect",
            "approximated");

    private static final List<String> CHANNEL_KINDS = List.of("parameter", "part_opacity", "form", "dynamic_effect");

    private McpAnimationFrameSchemas() {}

    static Map<String, Object> evaluateDefinition() {
        final var input = new LinkedHashMap<String, Object>();
        input.put("sceneGuid", text(256));
        input.put("frames", nonEmptyBoundedArray(Map.of("type", "number"), McpAnimationFrameDomain.MAX_FRAMES));
        input.put("width", integer(1, McpRenderDomain.MAX_DIMENSION));
        input.put("height", integer(1, McpRenderDomain.MAX_DIMENSION));
        input.put("crop", McpRenderDomain.cropSchema());
        input.put("render", Map.of("type", "boolean"));
        input.put("includeFormAnimation", Map.of("type", "boolean"));
        input.put("onlyTrackGuids", boundedArray(text(512), McpAnimationFrameDomain.MAX_FILTER_ENTRIES));
        input.put("excludeTrackGuids", boundedArray(text(512), McpAnimationFrameDomain.MAX_FILTER_ENTRIES));
        input.put("expectedState", McpRenderDomain.bindingSchema());

        final var frameItem = new LinkedHashMap<String, Object>();
        frameItem.put("frame", Map.of("type", "number"));
        frameItem.put("poseHash", text(64));
        frameItem.put("parameters", parameterValueArraySchema());
        frameItem.put("partOpacities", partOpacityArraySchema());
        frameItem.put("appliedFormOverrides", array(text(256)));
        frameItem.put("width", nullable(integer(1, McpRenderDomain.MAX_DIMENSION)));
        frameItem.put("height", nullable(integer(1, McpRenderDomain.MAX_DIMENSION)));
        frameItem.put("mimeType", nullable(text(64)));
        frameItem.put("byteLength", nullable(integer(0, Integer.MAX_VALUE)));
        frameItem.put("sha256", nullable(text(64)));
        frameItem.put("imageIndex", nullable(integer(0, Integer.MAX_VALUE)));
        frameItem.put("diagnostics", array(text(1024)));

        final var success = new LinkedHashMap<String, Object>();
        success.put("ok", Map.of("const", true));
        success.put("state", McpRenderDomain.bindingSchema());
        success.put("animationName", text(256));
        success.put("sceneGuid", text(256));
        success.put("sceneName", text(256));
        success.put("playheadFrame", nullable(integer(Integer.MIN_VALUE, Integer.MAX_VALUE)));
        success.put("renderer", text(128));
        success.put("filter", filterSchema());
        success.put("frames", array(object(frameItem)));
        success.put("diagnostics", array(text(1024)));

        return Map.of(
                "name",
                McpAnimationFrameDomain.EVALUATE,
                "title",
                "Evaluate animation frames offline on detached snapshot",
                "description",
                "Captures one immutable animation scene and model snapshot on the UI thread, evaluates requested timeline frames off-thread in software with optional non-mutating track selection filters (onlyTrackGuids / excludeTrackGuids, including nested scene paths), and optionally software-rasterizes PNG frames via McpMeshRasterizer. Form Animation interpolation between keyframes is linear on exposed points and states (SDK keyframes do not expose Bezier handles for form curves). Never mutates live playheadFrame, soloSwitch, model parameters, or Undo history.",
                "inputSchema",
                object(input, List.of("frames")),
                "outputSchema",
                oneOfSuccessOrError(object(success)),
                "annotations",
                annotations(true, false, true));
    }

    static Map<String, Object> traceDefinition() {
        final var input = new LinkedHashMap<String, Object>();
        input.put("sceneGuid", text(256));
        input.put("frame", Map.of("type", "number"));
        input.put("parameterId", text(4096));
        input.put("partId", text(4096));
        input.put("includeSkipped", Map.of("type", "boolean"));
        input.put("includeFormAnimation", Map.of("type", "boolean"));
        input.put("onlyTrackGuids", boundedArray(text(512), McpAnimationFrameDomain.MAX_FILTER_ENTRIES));
        input.put("excludeTrackGuids", boundedArray(text(512), McpAnimationFrameDomain.MAX_FILTER_ENTRIES));
        input.put("expectedState", McpRenderDomain.bindingSchema());

        final var contribution = new LinkedHashMap<String, Object>();
        contribution.put("order", integer(0, Integer.MAX_VALUE));
        contribution.put("channelKind", Map.of("enum", CHANNEL_KINDS));
        contribution.put("channelId", text(4096));
        contribution.put("trackGuid", text(256));
        contribution.put("trackName", text(256));
        contribution.put("trackPath", text(4096));
        contribution.put("sceneGuid", text(256));
        contribution.put("sceneName", text(256));
        contribution.put("scenePath", text(4096));
        contribution.put("effectId", text(256));
        contribution.put("attributeGuid", nullable(text(256)));
        contribution.put("beforeValue", nullable(Map.of("type", "number")));
        contribution.put("afterValue", nullable(Map.of("type", "number")));
        contribution.put("weight", Map.of("type", "number"));
        contribution.put("reason", Map.of("enum", CONTRIBUTION_REASONS));
        contribution.put("note", nullable(text(1024)));

        final var success = new LinkedHashMap<String, Object>();
        success.put("ok", Map.of("const", true));
        success.put("state", McpRenderDomain.bindingSchema());
        success.put("animationName", text(256));
        success.put("sceneGuid", text(256));
        success.put("sceneName", text(256));
        success.put("frame", Map.of("type", "number"));
        success.put("playheadFrame", nullable(integer(Integer.MIN_VALUE, Integer.MAX_VALUE)));
        success.put("filter", filterSchema());
        success.put("contributions", array(object(contribution)));
        success.put("finalParameters", parameterValueArraySchema());
        success.put("finalPartOpacities", partOpacityArraySchema());
        success.put("diagnostics", array(text(1024)));

        return Map.of(
                "name",
                McpAnimationFrameDomain.TRACE,
                "title",
                "Trace animation channel writes and overrides offline",
                "description",
                "Captures one immutable animation scene and model snapshot on the UI thread and returns an ordered list of channel write contributions at the requested frame for a specific parameterId, partId, or all active channels. Explains applied, overridden, muted, hidden, filtered_out, zero_weight, inactive_attribute, out_of_range, unsupported_dynamic_effect, and approximated writes (Form Animation interpolation between keyframes is linear on exposed points/states because SDK keyframes do not expose Bezier handles for form curves) without mutating live editor state or Undo history.",
                "inputSchema",
                object(input, List.of("frame")),
                "outputSchema",
                oneOfSuccessOrError(object(success)),
                "annotations",
                annotations(true, false, true));
    }

    private static Map<String, Object> parameterValueArraySchema() {
        final var item = new LinkedHashMap<String, Object>();
        item.put("parameterId", text(4096));
        item.put("value", Map.of("type", "number"));
        return array(object(item));
    }

    private static Map<String, Object> partOpacityArraySchema() {
        final var item = new LinkedHashMap<String, Object>();
        item.put("partId", text(4096));
        item.put("opacity", Map.of("type", "number"));
        return array(object(item));
    }

    private static Map<String, Object> filterSchema() {
        final var filter = new LinkedHashMap<String, Object>();
        filter.put("onlyTrackGuids", array(text(512)));
        filter.put("excludeTrackGuids", array(text(512)));
        return object(filter);
    }

    private static Map<String, Object> oneOfSuccessOrError(final Map<String, Object> successSchema) {
        final var error = new LinkedHashMap<String, Object>();
        error.put("ok", Map.of("const", false));
        error.put("error", text(128));
        error.put("message", text(2048));
        return Map.of("oneOf", List.of(object(error), successSchema));
    }

    private static Map<String, Object> annotations(
            final boolean readOnly, final boolean destructive, final boolean idempotent) {
        return Map.of(
                "readOnlyHint",
                readOnly,
                "destructiveHint",
                destructive,
                "idempotentHint",
                idempotent,
                "openWorldHint",
                false);
    }
}
