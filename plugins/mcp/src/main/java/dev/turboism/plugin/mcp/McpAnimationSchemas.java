package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** JSON schemas for the animation timeline authoring MCP tools. */
final class McpAnimationSchemas {

    private static final List<String> CURVE_TYPES = List.of("LINEAR", "BEZIER", "SMOOTH", "STEP", "INVERSE_STEP");
    private static final List<String> TRACK_KINDS =
            List.of("GROUP", "LIVE2D_MODEL", "SOUND", "SCENE", "IMAGE", "GUIDE_IMAGE", "TEXT", "MOC3");
    private static final List<String> FORM_SCOPES = List.of("GLOBAL", "LOCAL");

    private McpAnimationSchemas() {}

    static Map<String, Object> readDefinition() {
        var input = new LinkedHashMap<String, Object>();
        input.put("sceneGuid", text(256));
        input.put("includeKeyframes", Map.of("type", "boolean"));
        input.put("includeFormAnimation", Map.of("type", "boolean"));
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
                                "rename",
                                "activate",
                                "setDefaultCurveType",
                                "create",
                                "duplicate",
                                "reorder",
                                "delete",
                                "setTiming",
                                "setCanvas",
                                "setLoopMotion",
                                "setWorkspaceRange",
                                "setTag",
                                "setMarker",
                                "removeMarker",
                                "addGroupTrack",
                                "addTrack",
                                "removeTrack",
                                "reorderTrack",
                                "setTrackProperties",
                                "addChildGroup",
                                "addChildTrack",
                                "bindTrackAsset",
                                "setTrackUserDataEvent",
                                "removeTrackUserDataEvent",
                                "moveChildTrack",
                                "removeChildTrack")));
        input.put("sceneGuid", text(256));
        input.put("trackGuid", text(256));
        input.put("childTrackGuid", text(256));
        input.put("trackKind", Map.of("enum", TRACK_KINDS));
        input.put("assetGrantId", text(128));
        input.put("textContent", Map.of("type", "string", "maxLength", 65536));
        input.put("linkedSceneGuid", text(256));
        input.put("name", text(256));
        input.put("value", text(4096));
        input.put("curveType", Map.of("enum", CURVE_TYPES));
        input.put("targetIndex", integer(0, Integer.MAX_VALUE));
        input.put("startFrame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        input.put("endFrame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        input.put("durationFrames", integer(1, Integer.MAX_VALUE));
        input.put("framesPerSecond", Map.of("type", "number"));
        input.put("width", integer(1, Integer.MAX_VALUE));
        input.put("height", integer(1, Integer.MAX_VALUE));
        input.put("loopMotion", Map.of("type", "boolean"));
        input.put("tag", nullable(text(256)));
        input.put("frame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        input.put("label", text(256));
        input.put("visible", Map.of("type", "boolean"));
        input.put("editable", Map.of("type", "boolean"));
        input.put("muted", Map.of("type", "boolean"));
        input.put("repeat", Map.of("type", "boolean"));
        return Map.of(
                "name",
                McpAnimationDomain.SCENE_WRITE,
                "title",
                "Write animation scenes and tracks",
                "description",
                "Mutates animation scene lifecycle (create, duplicate, reorder, delete), scene settings (rename, activate, default curve type, timing, canvas, looping, work area, tag, markers), and track hierarchy/properties using verified host operations inside a native Undo envelope.",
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
                                "record",
                                "setAttributeProperties")));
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
        input.put("active", Map.of("type", "boolean"));
        input.put("editable", Map.of("type", "boolean"));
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
        input.put("mode", Map.of("enum", List.of("evaluated", "physics")));
        input.put("animationName", text(256));
        input.put("sceneGuid", text(256));
        input.put("trackGuid", text(256));
        input.put("attributeGuid", text(256));
        input.put("fromFrame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        input.put("toFrame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        input.put("stepFrames", integer(1, Integer.MAX_VALUE));
        input.put("curveType", Map.of("enum", CURVE_TYPES));
        input.put("physicsGroupIds", Map.of("type", "array", "items", text(256), "maxItems", 128));
        input.put("outputParameterIds", Map.of("type", "array", "items", text(256), "maxItems", 256));
        input.put("physicsFps", Map.of("type", "number", "exclusiveMinimum", 0));
        input.put("excludeBreathParameter", Map.of("type", "boolean"));
        input.put("curveMode", Map.of("enum", List.of("OPTIMAL_CURVE", "EVERY_FRAME")));
        input.put("duplicateSceneBackup", Map.of("type", "boolean"));
        return Map.of(
                "name",
                McpAnimationDomain.BAKE,
                "title",
                "Bake evaluated or physics animation curves",
                "description",
                "Runs animation baking in one native Undo step. Default mode 'evaluated' (5.2.00-5.3.05) samples a single attribute across [fromFrame, toFrame] and restores playhead. Mode 'physics' (5.0.00-5.3.05) runs non-dialog native multi-output physics simulation with two-loop settle pass, optional optimal Bezier curve fitting, ParamBreath exclusion, and optional _COPY scene backup.",
                "inputSchema",
                object(input, List.of("operationId")),
                "outputSchema",
                oneOfSuccessOrError(bakeSuccessSchema()),
                "annotations",
                annotations(false, false, true));
    }

    static Map<String, Object> formReadDefinition() {
        var input = new LinkedHashMap<String, Object>();
        input.put("sceneGuid", text(256));
        input.put("trackGuid", text(256));
        input.put("scope", Map.of("enum", FORM_SCOPES));
        input.put("objectGuid", text(256));
        var success = new LinkedHashMap<String, Object>();
        success.put("ok", Map.of("const", true));
        success.put("sceneGuid", text(256));
        success.put("trackGuid", text(256));
        success.put("tracks", Map.of("type", "array", "items", Map.of("type", "object")));
        return Map.of(
                "name",
                McpAnimationDomain.FORM_READ,
                "title",
                "Read Form Animation tracks and keyframes",
                "description",
                "Reads Form Animation object tracks, keyframes, and control point coordinates on a Live2D model track, optionally filtered by coordinate scope or object GUID.",
                "inputSchema",
                object(input, List.of("trackGuid")),
                "outputSchema",
                oneOfSuccessOrError(object(success)),
                "annotations",
                annotations(true, false, true));
    }

    static Map<String, Object> formWriteDefinition() {
        var input = new LinkedHashMap<String, Object>();
        input.put("operationId", text(128));
        input.put("action", Map.of("enum", List.of("createFormKeyframe", "updateFormKeyframe", "removeFormKeyframe")));
        input.put("sceneGuid", text(256));
        input.put("trackGuid", text(256));
        input.put("objectGuid", text(256));
        input.put("scope", Map.of("enum", FORM_SCOPES));
        input.put("frame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        input.put("copyPreviousForm", Map.of("type", "boolean"));
        input.put(
                "points",
                Map.of(
                        "type",
                        "array",
                        "minItems",
                        1,
                        "items",
                        object(
                                Map.of("x", Map.of("type", "number"), "y", Map.of("type", "number")),
                                List.of("x", "y"))));
        return Map.of(
                "name",
                McpAnimationDomain.FORM_WRITE,
                "title",
                "Write Form Animation keyframes",
                "description",
                "Creates, updates control points of, or removes Form Animation keyframes on a Live2D model track inside a single native Undo envelope.",
                "inputSchema",
                object(input, List.of("operationId", "action", "trackGuid", "objectGuid", "scope", "frame")),
                "outputSchema",
                oneOfSuccessOrError(writeSuccessSchema()),
                "annotations",
                annotations(false, false, true));
    }

    private static Map<String, Object> bakeSuccessSchema() {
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
        return object(success, List.of("ok", "operationId", "action"));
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
