package dev.turboism.plugin.mcp.domain.animation;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Shared JSON schema fragments and tool annotation helpers for animation MCP tools. */
final class McpAnimationSchemaHelpers {

    private McpAnimationSchemaHelpers() {}

    static Map<String, Object> bakeSuccessSchema() {
        var success = new LinkedHashMap<String, Object>();
        success.put("ok", Map.of("const", true));
        success.put("operationId", text(128));
        success.put("action", text(64));
        success.put("affectedCount", nullable(integer(0, Integer.MAX_VALUE)));
        success.put("createdGuid", nullable(text(256)));
        success.put("mode", text(32));
        success.put("animationName", text(256));
        success.put("sceneGuid", text(256));
        success.put("trackGuid", text(256));
        success.put("startFrame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        success.put("endFrame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        success.put("physicsFps", Map.of("type", "number"));
        success.put("curveMode", text(32));
        success.put("backupSceneGuid", nullable(text(256)));
        success.put("backupSceneName", nullable(text(256)));
        success.put("bakedParameterIds", Map.of("type", "array", "items", text(256)));
        success.put("keyframesByParameter", Map.of("type", "object"));
        success.put("clearedSourceEffect", Map.of("type", "boolean"));
        return object(success, List.of("ok", "operationId", "action"));
    }

    static Map<String, Object> rgbaColorSchema() {
        var props = new LinkedHashMap<String, Object>();
        props.put("red", Map.of("type", "number", "minimum", 0, "maximum", 1));
        props.put("green", Map.of("type", "number", "minimum", 0, "maximum", 1));
        props.put("blue", Map.of("type", "number", "minimum", 0, "maximum", 1));
        props.put("alpha", Map.of("type", "number", "minimum", 0, "maximum", 1));
        return object(props, List.of("red", "green", "blue", "alpha"));
    }

    static Map<String, Object> textStyleSchema() {
        var props = new LinkedHashMap<String, Object>();
        props.put("fontName", text(256));
        props.put("fontStyle", integer(0, 3));
        props.put("fontSize", Map.of("type", "number", "exclusiveMinimum", 0));
        props.put("fillColor", rgbaColorSchema());
        props.put("strokeColor", rgbaColorSchema());
        props.put("strokeWidth", Map.of("type", "number", "minimum", 0));
        props.put("lineFeed", Map.of("type", "number", "minimum", 0));
        props.put("verticalLine", Map.of("type", "boolean"));
        props.put("textAlign", Map.of("enum", List.of("ALIGN_LEFT_OR_TOP", "ALIGN_CENTER", "ALIGN_RIGHT_OR_BOTTOM")));
        props.put("cap", integer(0, 2));
        props.put("join", integer(0, 2));
        props.put("miterLimit", Map.of("type", "number"));
        return object(
                props,
                List.of(
                        "fontName",
                        "fontStyle",
                        "fontSize",
                        "fillColor",
                        "strokeColor",
                        "strokeWidth",
                        "lineFeed",
                        "verticalLine",
                        "textAlign",
                        "cap",
                        "join",
                        "miterLimit"));
    }

    static Map<String, Object> handleSchema() {
        var props = new LinkedHashMap<String, Object>();
        props.put("frame", Map.of("type", "number"));
        props.put("value", Map.of("type", "number"));
        props.put("corner", Map.of("type", "boolean"));
        return object(props, List.of("frame", "value", "corner"));
    }

    static Map<String, Object> writeSuccessSchema() {
        var success = new LinkedHashMap<String, Object>();
        success.put("ok", Map.of("const", true));
        success.put("operationId", text(128));
        success.put("action", text(64));
        success.put("affectedCount", nullable(integer(0, Integer.MAX_VALUE)));
        success.put("createdGuid", nullable(text(256)));
        return object(success, List.of("ok", "operationId", "action"));
    }

    static Map<String, Object> issueSchema() {
        final Map<String, Object> props = new LinkedHashMap<>();
        props.put("code", text(64));
        props.put("trackGuid", nullable(text(256)));
        props.put("attributeGuid", nullable(text(256)));
        props.put("sourceFrame", nullable(integer(Integer.MIN_VALUE, Integer.MAX_VALUE)));
        props.put("targetFrame", nullable(integer(Integer.MIN_VALUE, Integer.MAX_VALUE)));
        props.put("message", text(512));
        return object(props, List.of("code", "message"));
    }

    static Map<String, Object> oneOfSuccessOrError(final Map<String, Object> success) {
        return Map.of("oneOf", List.of(success, object(Map.of("ok", Map.of("const", false), "error", text(128)))));
    }

    static Map<String, Object> oneOfSuccessOrPreflightError(final Map<String, Object> success) {
        final Map<String, Object> errProps = new LinkedHashMap<>();
        errProps.put("ok", Map.of("const", false));
        errProps.put("error", text(128));
        errProps.put("issues", Map.of("type", "array", "items", issueSchema()));
        return Map.of("type", "object", "oneOf", List.of(success, object(errProps, List.of("ok", "error"))));
    }

    static Map<String, Object> annotations(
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
