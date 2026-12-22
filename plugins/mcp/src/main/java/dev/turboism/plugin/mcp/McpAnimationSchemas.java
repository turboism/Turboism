package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** JSON schemas for the animation timeline authoring MCP tools. */
final class McpAnimationSchemas {

    private static final List<String> CURVE_TYPES = List.of("LINEAR", "BEZIER", "SMOOTH", "STEP", "INVERSE_STEP");
    private static final List<String> TRACK_KINDS =
            List.of("GROUP", "LIVE2D_MODEL", "SCENE", "IMAGE", "GUIDE_IMAGE", "TEXT", "MOC3", "SOUND", "OTHER");

    private McpAnimationSchemas() {}

    static Map<String, Object> readDefinition() {
        var input = new LinkedHashMap<String, Object>();
        input.put("sceneGuid", text(256));
        input.put("includeKeyframes", Map.of("type", "boolean"));
        var success = new LinkedHashMap<String, Object>();
        success.put("ok", Map.of("const", true));
        success.put("animationName", text(256));
        success.put("sceneCount", integer(0, Integer.MAX_VALUE));
        success.put("currentSceneName", nullable(text(256)));
        success.put("sceneNames", Map.of("type", "array", "items", text(256)));
        success.put("scenes", Map.of("type", "array", "items", Map.of("type", "object")));
        return Map.of(
                "name",
                McpAnimationDomain.READ,
                "title",
                "Read animation timeline document",
                "description",
                "Reads the active document's animation timeline: scenes, tags, markers, FPS, duration, playhead, tracks, attributes, and optionally keyframes with Bezier handles.",
                "inputSchema",
                object(input, List.of()),
                "outputSchema",
                oneOfSuccessOrError(object(success)),
                "annotations",
                annotations(true, false, true));
    }

    static Map<String, Object> sceneWriteDefinition() {
        var input = new LinkedHashMap<String, Object>();
        input.put("operationId", text(128));
        input.put(
                "action",
                Map.of(
                        "enum",
                        List.of(
                                "create",
                                "delete",
                                "rename",
                                "activate",
                                "setDefaultCurveType",
                                "setTag",
                                "setMarker",
                                "removeMarker",
                                "clearMarkers",
                                "setDurationFrames",
                                "setFramesPerSecond",
                                "setCanvasSize",
                                "setLoopMotion",
                                "setWorkspaceRange")));
        input.put("sceneGuid", text(256));
        input.put("name", text(256));
        input.put("curveType", Map.of("enum", CURVE_TYPES));
        input.put("tag", nullable(text(256)));
        input.put("frame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        input.put("text", text(1024));
        input.put("durationFrames", integer(1, Integer.MAX_VALUE));
        input.put("framesPerSecond", Map.of("type", "number"));
        input.put("width", integer(1, 65535));
        input.put("height", integer(1, 65535));
        input.put("loopMotion", Map.of("type", "boolean"));
        input.put("startFrame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        input.put("endFrame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        return Map.of(
                "name",
                McpAnimationDomain.SCENE_WRITE,
                "title",
                "Write animation scene metadata or lifecycle",
                "description",
                "Mutates an animation scene (rename, activate, setDefaultCurveType, or scene lifecycle/configuration writes). Operations without verified host evidence fail closed with UNAVAILABLE.",
                "inputSchema",
                object(input, List.of("operationId", "action")),
                "outputSchema",
                oneOfSuccessOrError(writeSuccessSchema()),
                "annotations",
                annotations(false, false, true));
    }

    static Map<String, Object> trackWriteDefinition() {
        var input = new LinkedHashMap<String, Object>();
        input.put("operationId", text(128));
        input.put(
                "action",
                Map.of(
                        "enum",
                        List.of(
                                "create",
                                "remove",
                                "rename",
                                "setStartFrame",
                                "setDurationFrames",
                                "setVisible",
                                "setMuted",
                                "setRepeat",
                                "moveToGroup")));
        input.put("sceneGuid", text(256));
        input.put("trackGuid", text(256));
        input.put("name", text(256));
        input.put("kind", Map.of("enum", TRACK_KINDS));
        input.put("startFrame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        input.put("durationFrames", integer(1, Integer.MAX_VALUE));
        input.put("visible", Map.of("type", "boolean"));
        input.put("muted", Map.of("type", "boolean"));
        input.put("repeat", Map.of("type", "boolean"));
        input.put("groupTrackGuid", nullable(text(256)));
        return Map.of(
                "name",
                McpAnimationDomain.TRACK_WRITE,
                "title",
                "Write animation track lifecycle or properties",
                "description",
                "Creates, removes, renames, configures, or regroups animation tracks. Operations without verified host evidence fail closed with UNAVAILABLE.",
                "inputSchema",
                object(input, List.of("operationId", "action")),
                "outputSchema",
                oneOfSuccessOrError(writeSuccessSchema()),
                "annotations",
                annotations(false, false, true));
    }

    static Map<String, Object> keyframeWriteDefinition() {
        var input = new LinkedHashMap<String, Object>();
        input.put("operationId", text(128));
        input.put(
                "action",
                Map.of(
                        "enum",
                        List.of(
                                "setScalar",
                                "setPoint",
                                "remove",
                                "offset",
                                "scaleTimes",
                                "quantize",
                                "copyFrom",
                                "applyCurveType",
                                "setBezierHandles",
                                "setInHandle",
                                "setOutHandle",
                                "record")));
        input.put("sceneGuid", text(256));
        input.put("trackGuid", text(256));
        input.put("attributeGuid", text(256));
        input.put("sourceAttributeGuid", text(256));
        input.put("frame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        input.put("fromFrame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        input.put("toFrame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        input.put("frameDelta", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        input.put("originFrame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        input.put("stepFrames", integer(1, Integer.MAX_VALUE));
        input.put("factor", Map.of("type", "number"));
        input.put("value", Map.of("type", "number"));
        input.put("x", Map.of("type", "number"));
        input.put("y", Map.of("type", "number"));
        input.put("replace", Map.of("type", "boolean"));
        input.put("curveType", Map.of("enum", CURVE_TYPES));
        input.put("inHandle", handleSchema());
        input.put("outHandle", handleSchema());
        return Map.of(
                "name",
                McpAnimationDomain.KEYFRAME_WRITE,
                "title",
                "Write animation keyframes and Bezier handles",
                "description",
                "Sets, removes, transforms, copies, records, or adjusts curve types and Bezier handles on animation attribute keyframes inside a native Undo envelope.",
                "inputSchema",
                object(input, List.of("operationId", "action", "attributeGuid")),
                "outputSchema",
                oneOfSuccessOrError(writeSuccessSchema()),
                "annotations",
                annotations(false, false, true));
    }

    static Map<String, Object> playbackDefinition() {
        var input = new LinkedHashMap<String, Object>();
        input.put("operationId", text(128));
        input.put("action", Map.of("enum", List.of("getPlayhead", "seek", "activateScene")));
        input.put("sceneGuid", text(256));
        input.put("frame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        var success = new LinkedHashMap<String, Object>();
        success.put("ok", Map.of("const", true));
        success.put("action", text(64));
        success.put("sceneGuid", text(256));
        success.put("sceneName", text(256));
        success.put("playheadFrame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        success.put("current", Map.of("type", "boolean"));
        return Map.of(
                "name",
                McpAnimationDomain.PLAYBACK,
                "title",
                "Control animation playback and active scene",
                "description",
                "Reads or seeks the playhead frame on an animation scene, or switches the active animation scene.",
                "inputSchema",
                object(input, List.of("action")),
                "outputSchema",
                oneOfSuccessOrError(object(success)),
                "annotations",
                annotations(false, false, true));
    }

    static Map<String, Object> bakeDefinition() {
        var input = new LinkedHashMap<String, Object>();
        input.put("operationId", text(128));
        input.put("sceneGuid", text(256));
        input.put("trackGuid", text(256));
        input.put("attributeGuid", text(256));
        input.put("fromFrame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        input.put("toFrame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        input.put("stepFrames", integer(1, Integer.MAX_VALUE));
        input.put("curveType", Map.of("enum", CURVE_TYPES));
        return Map.of(
                "name",
                McpAnimationDomain.BAKE,
                "title",
                "Bake evaluated animation curves",
                "description",
                "Samples evaluated parameter values across [fromFrame, toFrame] in phase 1, restores the original playhead, and writes all baked keyframes in a single native Undo step.",
                "inputSchema",
                object(input, List.of("operationId", "attributeGuid", "fromFrame", "toFrame", "stepFrames")),
                "outputSchema",
                oneOfSuccessOrError(writeSuccessSchema()),
                "annotations",
                annotations(false, false, true));
    }

    private static Map<String, Object> handleSchema() {
        var props = new LinkedHashMap<String, Object>();
        props.put("frame", Map.of("type", "number"));
        props.put("value", Map.of("type", "number"));
        props.put("corner", Map.of("type", "boolean"));
        return object(props, List.of("frame", "value", "corner"));
    }

    private static Map<String, Object> writeSuccessSchema() {
        var success = new LinkedHashMap<String, Object>();
        success.put("ok", Map.of("const", true));
        success.put("operationId", text(128));
        success.put("action", text(64));
        success.put("affectedCount", nullable(integer(0, Integer.MAX_VALUE)));
        success.put("createdGuid", nullable(text(256)));
        return object(success, List.of("ok", "operationId", "action"));
    }

    private static Map<String, Object> oneOfSuccessOrError(final Map<String, Object> success) {
        return Map.of("oneOf", List.of(success, object(Map.of("ok", Map.of("const", false), "error", text(128)))));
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
