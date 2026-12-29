package dev.turboism.plugin.mcp.domain.animation;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.sdk.cubism.model.AnimationCurveTools;
import dev.turboism.sdk.cubism.model.AnimationEasingPreset;
import dev.turboism.sdk.cubism.model.AnimationResourceKind;
import dev.turboism.sdk.cubism.model.AnimationScene;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** JSON schemas for the animation timeline authoring MCP tools. */
final class McpAnimationSchemas {

    private static final List<String> CURVE_TYPES = List.of("LINEAR", "BEZIER", "SMOOTH", "STEP", "INVERSE_STEP");
    private static final List<String> EASING_PRESETS =
            Arrays.stream(AnimationEasingPreset.values()).map(Enum::name).toList();
    private static final List<String> LOOP_ANCHORS = Arrays.stream(AnimationCurveTools.LoopAnchor.values())
            .map(Enum::name)
            .toList();
    private static final List<String> BATCH_ACTIONS = List.of(
            "setScalar",
            "setPoint",
            "setPointCorner",
            "remove",
            "setCurveType",
            "setBezierHandles",
            "setForceFixSmoothHandle",
            "applyEasingPreset",
            "tidyHandles",
            "applyFrameStep",
            "closeLoop");
    private static final List<String> TRACK_KINDS =
            List.of("GROUP", "LIVE2D_MODEL", "SOUND", "SCENE", "IMAGE", "GUIDE_IMAGE", "TEXT", "MOC3");
    private static final List<String> FORM_SCOPES = List.of("GLOBAL", "LOCAL");

    private McpAnimationSchemas() {}

    static Map<String, Object> readDefinition() {
        var input = new LinkedHashMap<String, Object>();
        input.put("sceneGuid", text(256));
        input.put("includeKeyframes", Map.of("type", "boolean"));
        input.put("includeFormAnimation", Map.of("type", "boolean"));
        input.put("includeCapabilities", Map.of("type", "boolean"));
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
                                "setDefaultPartCurveType",
                                "setLockMarker",
                                "setFreezeMode",
                                "setFreezePos",
                                "setFixAspect",
                                "setExportMotionFile",
                                "setLoopMotionEditAssist",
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
                                "removeChildTrack",
                                "setSceneTrackSettings",
                                "setTextStyle")));
        input.put("sceneGuid", text(256));
        input.put("trackGuid", text(256));
        input.put("childTrackGuid", text(256));
        input.put("trackKind", Map.of("enum", TRACK_KINDS));
        input.put("assetGrantId", text(128));
        input.put("textContent", Map.of("type", "string", "maxLength", 65536));
        input.put("textStyle", textStyleSchema());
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
        input.put("lockMarker", Map.of("type", "boolean"));
        input.put("freezeMode", Map.of("type", "boolean"));
        input.put("freezePos", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        input.put("fixAspect", Map.of("type", "boolean"));
        input.put("exportMotionFile", Map.of("type", "boolean"));
        input.put("loopMotionEditAssist", Map.of("type", "boolean"));
        input.put("tag", nullable(text(256)));
        input.put("frame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        input.put("label", text(256));
        input.put("visible", Map.of("type", "boolean"));
        input.put("editable", Map.of("type", "boolean"));
        input.put("muted", Map.of("type", "boolean"));
        input.put("repeat", Map.of("type", "boolean"));
        input.put("guide", Map.of("type", "boolean"));
        input.put("soloSwitch", Map.of("type", "boolean"));
        input.put("workAreaReferenced", Map.of("type", "boolean"));
        input.put("timeRemapped", Map.of("type", "boolean"));
        input.put("resetEffects", Map.of("type", "boolean"));
        input.put("internalOffset", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        input.put(
                "originPoint",
                object(Map.of("x", Map.of("type", "number"), "y", Map.of("type", "number")), List.of("x", "y")));
        return Map.of(
                "name",
                McpAnimationDomain.SCENE_WRITE,
                "title",
                "Write animation scenes and tracks",
                "description",
                "Mutates animation scene lifecycle (create, duplicate, reorder, delete), scene settings (rename, activate, default parameter/part curve types, timing, canvas, aspect ratio lock, looping, loop motion edit assist on 5.2+, work area, tag, markers, marker lock, freeze frame mode/position, motion export flag), and track hierarchy/properties (including solo switch, internal offset, origin point, text track typography/color/stroke styling via setTextStyle/setTrackProperties/textStyle, and nested scene track work-area and time remapping configuration) using verified host operations inside a native Undo envelope. bindTrackAsset accepts resetEffects=false to replace a referenced scene while keeping existing placement and time remapping curves.",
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
                                "setPointCorner",
                                "remove",
                                "offset",
                                "scaleTimes",
                                "quantize",
                                "copyFrom",
                                "applyCurveType",
                                "setBezierHandles",
                                "setInHandle",
                                "setOutHandle",
                                "setForceFixSmoothHandle",
                                "record",
                                "setAttributeProperties",
                                "setFade")));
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
        input.put("pointCorner", Map.of("type", "boolean"));
        input.put("replace", Map.of("type", "boolean"));
        input.put("curveType", Map.of("enum", CURVE_TYPES));
        input.put("inHandle", handleSchema());
        input.put("outHandle", handleSchema());
        input.put("forceFixSmoothHandle", Map.of("type", "boolean"));
        input.put("active", Map.of("type", "boolean"));
        input.put("editable", Map.of("type", "boolean"));
        input.put("fadeInMillis", nullable(integer(0, Integer.MAX_VALUE)));
        input.put("fadeOutMillis", nullable(integer(0, Integer.MAX_VALUE)));
        return Map.of(
                "name",
                McpAnimationDomain.KEYFRAME_WRITE,
                "title",
                "Write animation keyframes, Bezier handles, and native fades",
                "description",
                "Sets, removes, transforms, copies, records, or adjusts curve types, Bezier handles, properties, and native per-attribute fade durations on animation attributes inside a native Undo envelope.",
                "inputSchema",
                object(input, List.of("operationId", "action", "attributeGuid")),
                "outputSchema",
                oneOfSuccessOrError(writeSuccessSchema()),
                "annotations",
                annotations(false, false, true));
    }

    static Map<String, Object> keyframeBatchWriteDefinition() {
        var opProps = new LinkedHashMap<String, Object>();
        opProps.put("action", Map.of("enum", BATCH_ACTIONS));
        opProps.put("attributeGuid", text(256));
        opProps.put("frame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        opProps.put("startFrame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        opProps.put("endFrame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        opProps.put("value", Map.of("type", "number"));
        opProps.put("x", Map.of("type", "number"));
        opProps.put("y", Map.of("type", "number"));
        opProps.put("pointCorner", Map.of("type", "boolean"));
        opProps.put("curveType", Map.of("enum", CURVE_TYPES));
        opProps.put("preset", Map.of("enum", EASING_PRESETS));
        opProps.put("stepFrames", integer(2, Integer.MAX_VALUE));
        opProps.put("anchor", Map.of("enum", LOOP_ANCHORS));
        opProps.put("alignTangents", Map.of("type", "boolean"));
        opProps.put("inHandle", handleSchema());
        opProps.put("outHandle", handleSchema());
        opProps.put("forceFixSmoothHandle", Map.of("type", "boolean"));
        var input = new LinkedHashMap<String, Object>();
        input.put("operationId", text(128));
        input.put("sceneGuid", text(256));
        input.put(
                "operations",
                Map.of(
                        "type",
                        "array",
                        "maxItems",
                        AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS,
                        "items",
                        object(opProps, List.of("action", "attributeGuid"))));
        var success = new LinkedHashMap<String, Object>();
        success.put("ok", Map.of("const", true));
        success.put("operationId", text(128));
        success.put("action", text(64));
        success.put("affectedCount", integer(0, Integer.MAX_VALUE));
        success.put("appliedOperations", integer(0, Integer.MAX_VALUE));
        success.put("affectedAttributes", integer(0, Integer.MAX_VALUE));
        success.put("materializedKeyframes", integer(0, Integer.MAX_VALUE));
        success.put("closedAttributes", Map.of("type", "array", "items", text(256)));
        success.put(
                "skippedAttributes",
                Map.of(
                        "type",
                        "array",
                        "items",
                        object(
                                Map.of("attributeGuid", text(256), "reason", text(128)),
                                List.of("attributeGuid", "reason"))));
        return Map.of(
                "name",
                McpAnimationDomain.KEYFRAME_BATCH_WRITE,
                "title",
                "Atomically write animation keyframes, easing presets, handle tidying, frame steps, and loop closure across tracks",
                "description",
                "Applies up to 4096 keyframe, curve type, Bezier handle, named easing preset (25 standard presets across 8 families), handle tidying, frame-stepped STEP materialization, and seamless loop closure (closeLoop, including wildcard '*' across editable scene curves) operations across multiple tracks and attributes in one scene inside a single atomic native Undo transaction.",
                "inputSchema",
                object(input, List.of("operationId", "operations")),
                "outputSchema",
                oneOfSuccessOrError(object(success, List.of("ok", "operationId", "action"))),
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
                "Runs animation baking in one native Undo step. Default mode 'evaluated' (5.0.00-5.3.05) samples a single attribute across [fromFrame, toFrame] and restores playhead. Mode 'physics' (5.0.00-5.3.05) runs non-dialog native multi-output physics simulation with two-loop settle pass, optional optimal Bezier curve fitting, ParamBreath exclusion, and optional _COPY scene backup.",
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
        input.put("sampleFrame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        input.put("includeLegacyPoints", Map.of("type", "boolean"));
        var success = new LinkedHashMap<String, Object>();
        success.put("ok", Map.of("const", true));
        success.put("sceneGuid", text(256));
        success.put("trackGuid", text(256));
        success.put("formEditEffect", Map.of("type", List.of("object", "null")));
        success.put("tracks", Map.of("type", "array", "items", formObjectTrackSchema()));
        return Map.of(
                "name",
                McpAnimationDomain.FORM_READ,
                "title",
                "Read Form Animation tracks, effect, and diagnostics",
                "description",
                "Reads Form Animation effect settings, object tracks, keyframes (targetState and originalState covering points, drawOrder, opacity, multiplyColor, screenColor, rotation, and artPathPoints), time-remapping easing curves, parent deformer GUIDs, topology compatibility, and optional interpolatedFormState at sampleFrame. Set includeLegacyPoints=true to also include legacy top-level points, originalPoints, and interpolatedForm arrays.",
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
        input.put(
                "action",
                Map.of(
                        "enum",
                        List.of(
                                "createFormKeyframe",
                                "updateFormKeyframe",
                                "removeFormKeyframe",
                                "resetFormKeyframe",
                                "setFormEditEffect")));
        input.put("sceneGuid", text(256));
        input.put("trackGuid", text(256));
        input.put("objectGuid", text(256));
        input.put("scope", Map.of("enum", FORM_SCOPES));
        input.put("frame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        input.put("copyPreviousForm", Map.of("type", "boolean"));
        input.put("applyEditResult", Map.of("type", "boolean"));
        input.put("localFormAnimation", Map.of("type", "boolean"));
        input.put("flattenView", Map.of("type", "boolean"));
        input.put("points", Map.of("type", "array", "minItems", 1, "items", formPointSchema()));
        input.put("drawOrder", integer(0, 1000));
        input.put("opacity", Map.of("type", "number", "minimum", 0, "maximum", 1));
        input.put("multiplyColor", formColorSchema());
        input.put("screenColor", formColorSchema());
        input.put("rotation", formRotationSchema());
        input.put("artPathPoints", Map.of("type", "array", "minItems", 1, "items", formArtPathPointSchema()));
        return Map.of(
                "name",
                McpAnimationDomain.FORM_WRITE,
                "title",
                "Write Form Animation keyframes and effect",
                "description",
                "Creates, updates (control points and/or drawOrder, opacity, multiplyColor, screenColor, rotation, artPathPoints), removes, or resets Form Animation keyframes, or updates CMvEffect_FormEdit settings on a Live2D model track inside a single native Undo envelope.",
                "inputSchema",
                object(input, List.of("operationId", "action", "trackGuid")),
                "outputSchema",
                oneOfSuccessOrError(writeSuccessSchema()),
                "annotations",
                annotations(false, false, true));
    }

    private static Map<String, Object> formPointSchema() {
        return object(Map.of("x", Map.of("type", "number"), "y", Map.of("type", "number")), List.of("x", "y"));
    }

    private static Map<String, Object> formColorSchema() {
        var props = new LinkedHashMap<String, Object>();
        props.put("red", Map.of("type", "number", "minimum", 0, "maximum", 1));
        props.put("green", Map.of("type", "number", "minimum", 0, "maximum", 1));
        props.put("blue", Map.of("type", "number", "minimum", 0, "maximum", 1));
        props.put("alpha", Map.of("type", "number", "minimum", 0, "maximum", 1));
        return object(props, List.of("red", "green", "blue"));
    }

    private static Map<String, Object> formRotationSchema() {
        var props = new LinkedHashMap<String, Object>();
        props.put("angle", Map.of("type", "number"));
        props.put("originX", Map.of("type", "number"));
        props.put("originY", Map.of("type", "number"));
        props.put("scale", Map.of("type", "number", "exclusiveMinimum", 0));
        props.put("reflectedX", Map.of("type", "boolean"));
        props.put("reflectedY", Map.of("type", "boolean"));
        return object(props, List.of("angle", "originX", "originY", "scale", "reflectedX", "reflectedY"));
    }

    private static Map<String, Object> formArtPathPointSchema() {
        var props = new LinkedHashMap<String, Object>();
        props.put("pointId", text(256));
        props.put("x", Map.of("type", "number"));
        props.put("y", Map.of("type", "number"));
        props.put("width", Map.of("type", "number", "minimum", 0));
        props.put("opacity", Map.of("type", "number", "minimum", 0, "maximum", 1));
        props.put("color", formColorSchema());
        props.put("corner", Map.of("type", "boolean"));
        return object(props, List.of("x", "y", "width", "opacity"));
    }

    private static Map<String, Object> formStateSchema() {
        var props = new LinkedHashMap<String, Object>();
        props.put("points", Map.of("type", "array", "items", formPointSchema()));
        props.put("drawOrder", integer(0, 1000));
        props.put("opacity", Map.of("type", "number", "minimum", 0, "maximum", 1));
        props.put("multiplyColor", formColorSchema());
        props.put("screenColor", formColorSchema());
        props.put("rotation", formRotationSchema());
        props.put("artPathPoints", Map.of("type", "array", "items", formArtPathPointSchema()));
        return object(props, List.of("points"));
    }

    private static Map<String, Object> formKeyframeSchema() {
        var props = new LinkedHashMap<String, Object>();
        props.put("frame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        props.put("points", Map.of("type", "array", "items", formPointSchema()));
        props.put("originalPoints", Map.of("type", "array", "items", formPointSchema()));
        props.put("targetState", formStateSchema());
        props.put("originalState", formStateSchema());
        return object(props, List.of("frame"));
    }

    private static Map<String, Object> formObjectTrackSchema() {
        var props = new LinkedHashMap<String, Object>();
        props.put("objectGuid", text(256));
        props.put("objectName", Map.of("type", "string"));
        props.put("scope", Map.of("enum", FORM_SCOPES));
        props.put("parentDeformerGuid", Map.of("type", List.of("string", "null")));
        props.put("topologyMatched", Map.of("type", List.of("boolean", "null")));
        props.put("keyframes", Map.of("type", "array", "items", formKeyframeSchema()));
        props.put("timeRemapping", Map.of("type", List.of("object", "null")));
        props.put("interpolatedForm", nullable(Map.of("type", "array", "items", formPointSchema())));
        props.put("interpolatedFormState", nullable(formStateSchema()));
        return object(
                props,
                List.of(
                        "objectGuid",
                        "objectName",
                        "scope",
                        "parentDeformerGuid",
                        "topologyMatched",
                        "keyframes",
                        "timeRemapping"));
    }

    static Map<String, Object> effectsReadDefinition() {
        var input = new LinkedHashMap<String, Object>();
        input.put("sceneGuid", text(256));
        input.put("trackGuid", text(256));
        var success = new LinkedHashMap<String, Object>();
        success.put("ok", Map.of("const", true));
        success.put("sceneGuid", text(256));
        success.put("trackGuid", text(256));
        success.put("eyeBlinkEffect", nullable(eyeBlinkEffectSchema()));
        success.put("lipSyncEffect", nullable(lipSyncEffectSchema()));
        return Map.of(
                "name",
                McpAnimationDomain.EFFECTS_READ,
                "title",
                "Read timeline EyeBlink and LipSync effects",
                "description",
                "Reads the native timeline EyeBlink and LipSync effect configurations attached to a Live2D model or MOC3 track.",
                "inputSchema",
                object(input, List.of("trackGuid")),
                "outputSchema",
                oneOfSuccessOrError(object(success)),
                "annotations",
                annotations(true, false, true));
    }

    static Map<String, Object> effectsWriteDefinition() {
        var input = new LinkedHashMap<String, Object>();
        input.put("operationId", text(128));
        input.put("action", Map.of("enum", List.of("setEyeBlink", "setLipSync")));
        input.put("sceneGuid", text(256));
        input.put("trackGuid", text(256));
        input.put("active", Map.of("type", "boolean"));
        input.put("name", text(256));
        input.put("targetParameterIds", Map.of("type", "array", "items", text(256), "maxItems", 256));
        input.put("syncTrackGuid", nullable(text(256)));
        input.put("invert", Map.of("type", "boolean"));
        input.put("relative", Map.of("type", "boolean"));
        return Map.of(
                "name",
                McpAnimationDomain.EFFECTS_WRITE,
                "title",
                "Write timeline EyeBlink or LipSync effect",
                "description",
                "Updates the native timeline EyeBlink or LipSync effect configuration on a Live2D model or MOC3 track inside a single native Undo step.",
                "inputSchema",
                object(
                        input,
                        List.of(
                                "operationId",
                                "action",
                                "trackGuid",
                                "active",
                                "name",
                                "targetParameterIds",
                                "invert",
                                "relative")),
                "outputSchema",
                oneOfSuccessOrError(writeSuccessSchema()),
                "annotations",
                annotations(false, false, true));
    }

    static Map<String, Object> bookmarkReadDefinition() {
        var input = new LinkedHashMap<String, Object>();
        input.put("sceneGuid", text(256));
        var success = new LinkedHashMap<String, Object>();
        success.put("ok", Map.of("const", true));
        success.put("sceneName", text(256));
        success.put("sceneGuid", text(256));
        success.put("carrierTrackGuids", Map.of("type", "array", "items", text(256)));
        success.put("tracks", Map.of("type", "array", "items", bookmarkTrackSchema()));
        return Map.of(
                "name",
                McpAnimationDomain.BOOKMARK_READ,
                "title",
                "Read Animator parameter bookmarks",
                "description",
                "Reads the Animator parameter bookmark carrier track order plus every bookmark title, pinned parameter list, and label coordinate an animation scene holds.",
                "inputSchema",
                object(input, List.of()),
                "outputSchema",
                oneOfSuccessOrError(object(success)),
                "annotations",
                annotations(true, false, true));
    }

    static Map<String, Object> bookmarkWriteDefinition() {
        var input = new LinkedHashMap<String, Object>();
        input.put("operationId", text(128));
        input.put(
                "action",
                Map.of(
                        "enum",
                        List.of(
                                "createLabel",
                                "renameLabel",
                                "updateParameters",
                                "updatePosition",
                                "deleteLabel",
                                "moveLabel",
                                "moveCarrierTrack",
                                "copyLabels")));
        input.put("sceneGuid", text(256));
        input.put("trackGuid", text(256));
        input.put("labelIndex", integer(0, Integer.MAX_VALUE));
        input.put("toIndex", integer(0, Integer.MAX_VALUE));
        input.put("title", text(256));
        input.put("paramIds", Map.of("type", "array", "items", text(256), "maxItems", 1024));
        input.put("trackPosition", bookmarkPointSchema());
        input.put("canvasPosition", bookmarkPointSchema());
        input.put("viewPosition", bookmarkPointSchema());
        input.put("windowX", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        input.put("windowY", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        input.put("sourceTrackGuid", text(256));
        input.put("targetTrackGuids", Map.of("type", "array", "items", text(256), "maxItems", 256));
        input.put("labelIndices", Map.of("type", "array", "items", integer(0, Integer.MAX_VALUE), "maxItems", 1024));
        input.put(
                "conflictPolicy",
                Map.of("enum", List.of("SKIP_DUPLICATE_PARAMETERS", "OVERWRITE_SAME_TITLE", "APPEND_COPY")));
        var success = bookmarkWriteSuccessSchema();
        return Map.of(
                "name",
                McpAnimationDomain.BOOKMARK_WRITE,
                "title",
                "Write Animator parameter bookmarks",
                "description",
                "Creates, renames, re-parameterises, moves, or deletes Animator parameter bookmarks and carrier tracks, and copies bookmarks between model tracks without the native label copy dialog. Every call is one native Undo step.",
                "inputSchema",
                object(input, List.of("operationId", "action")),
                "outputSchema",
                oneOfSuccessOrError(success),
                "annotations",
                annotations(false, false, true));
    }

    private static Map<String, Object> bookmarkWriteSuccessSchema() {
        var target = new LinkedHashMap<String, Object>();
        target.put("trackGuid", text(256));
        target.put("copiedTitles", Map.of("type", "array", "items", text(256)));
        target.put("skippedReasons", Map.of("type", "array", "items", text(256)));
        target.put("missingParameters", Map.of("type", "array", "items", text(256)));
        var success = new LinkedHashMap<String, Object>();
        success.put("ok", Map.of("const", true));
        success.put("operationId", text(128));
        success.put("action", text(64));
        success.put("affectedCount", nullable(integer(0, Integer.MAX_VALUE)));
        success.put("createdGuid", nullable(text(256)));
        success.put("skippedCount", integer(0, Integer.MAX_VALUE));
        success.put("targets", Map.of("type", "array", "items", object(target)));
        return object(success, List.of("ok", "operationId", "action"));
    }

    private static Map<String, Object> bookmarkTrackSchema() {
        var label = new LinkedHashMap<String, Object>();
        label.put("index", integer(0, Integer.MAX_VALUE));
        label.put("title", text(256));
        label.put("paramIds", Map.of("type", "array", "items", text(256)));
        label.put("trackPosition", bookmarkPointSchema());
        label.put("canvasPosition", bookmarkPointSchema());
        label.put("viewPosition", bookmarkPointSchema());
        label.put("windowX", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        label.put("windowY", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        var track = new LinkedHashMap<String, Object>();
        track.put("trackGuid", text(256));
        track.put("trackName", text(256));
        track.put("labels", Map.of("type", "array", "items", object(label)));
        return object(track);
    }

    private static Map<String, Object> bookmarkPointSchema() {
        var point = new LinkedHashMap<String, Object>();
        point.put("x", Map.of("type", "number"));
        point.put("y", Map.of("type", "number"));
        return object(point);
    }

    static Map<String, Object> templateReadDefinition() {
        var input = new LinkedHashMap<String, Object>();
        input.put("sceneGuid", text(256));
        input.put("trackGuid", text(256));
        input.put("startFrame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        input.put("endFrame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        var success = new LinkedHashMap<String, Object>();
        success.put("ok", Map.of("const", true));
        success.put("sceneGuid", text(256));
        success.put("trackGuid", text(256));
        success.put("startFrame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        success.put("endFrame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        success.put("rows", Map.of("type", "array", "items", templateRowSchema()));
        return Map.of(
                "name",
                McpAnimationDomain.TEMPLATE_READ,
                "title",
                "Capture animation template from track",
                "description",
                "Captures a frame-range animation template (backed by native AnimationTemplateData and SelectedAttrRowInfo) from a track.",
                "inputSchema",
                object(input, List.of("trackGuid", "startFrame", "endFrame")),
                "outputSchema",
                oneOfSuccessOrError(object(success)),
                "annotations",
                annotations(true, false, true));
    }

    private static Map<String, Object> eyeBlinkEffectSchema() {
        var props = new LinkedHashMap<String, Object>();
        props.put("active", Map.of("type", "boolean"));
        props.put("name", text(256));
        props.put("targetParameterIds", Map.of("type", "array", "items", text(256)));
        props.put("invert", Map.of("type", "boolean"));
        props.put("relative", Map.of("type", "boolean"));
        return object(props);
    }

    private static Map<String, Object> lipSyncEffectSchema() {
        var props = new LinkedHashMap<String, Object>();
        props.put("active", Map.of("type", "boolean"));
        props.put("name", text(256));
        props.put("targetParameterIds", Map.of("type", "array", "items", text(256)));
        props.put("syncTrackGuid", nullable(text(256)));
        props.put("invert", Map.of("type", "boolean"));
        props.put("relative", Map.of("type", "boolean"));
        return object(props);
    }

    private static Map<String, Object> templateRowSchema() {
        var ptProps = new LinkedHashMap<String, Object>();
        ptProps.put("x", Map.of("type", "number"));
        ptProps.put("y", Map.of("type", "number"));
        var kfProps = new LinkedHashMap<String, Object>();
        kfProps.put("frame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        kfProps.put("value", nullable(Map.of("type", "number")));
        kfProps.put("pointValue", nullable(object(ptProps)));
        kfProps.put("pointCorner", nullable(Map.of("type", "boolean")));
        kfProps.put("curveType", nullable(Map.of("enum", CURVE_TYPES)));
        kfProps.put("inHandle", nullable(handleSchema()));
        kfProps.put("outHandle", nullable(handleSchema()));
        kfProps.put("forceFixSmoothHandle", nullable(Map.of("type", "boolean")));
        var props = new LinkedHashMap<String, Object>();
        props.put("attributeId", text(256));
        props.put("keyframes", Map.of("type", "array", "items", object(kfProps, List.of("frame"))));
        props.put("rangeMin", nullable(Map.of("type", "number")));
        props.put("rangeMax", nullable(Map.of("type", "number")));
        props.put("orderNumber", nullable(integer(Integer.MIN_VALUE, Integer.MAX_VALUE)));
        return object(props);
    }

    static Map<String, Object> templateApplyDefinition() {
        var input = new LinkedHashMap<String, Object>();
        input.put("operationId", text(128));
        input.put("sceneGuid", text(256));
        input.put("targetTrackGuid", text(256));
        input.put("targetStartFrame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        input.put("replaceExisting", Map.of("type", "boolean"));
        input.put("template", Map.of("type", "object"));
        var success = new LinkedHashMap<String, Object>();
        success.put("ok", Map.of("const", true));
        success.put("operationId", text(128));
        success.put("action", text(64));
        success.put("affectedCount", nullable(integer(0, Integer.MAX_VALUE)));
        success.put("createdGuid", nullable(text(256)));
        success.put("matchedAttributes", integer(0, Integer.MAX_VALUE));
        success.put("writtenKeyframes", integer(0, Integer.MAX_VALUE));
        success.put("unmatchedAttributeIds", Map.of("type", "array", "items", text(256)));
        return Map.of(
                "name",
                McpAnimationDomain.TEMPLATE_APPLY,
                "title",
                "Apply animation template to track",
                "description",
                "Applies a captured or constructed animation template onto a target track starting at targetStartFrame inside a single native Undo step.",
                "inputSchema",
                object(input, List.of("operationId", "targetTrackGuid", "targetStartFrame", "template")),
                "outputSchema",
                oneOfSuccessOrError(object(success, List.of("ok", "operationId", "action"))),
                "annotations",
                annotations(false, false, true));
    }

    static Map<String, Object> resourceReadDefinition() {
        var input = new LinkedHashMap<String, Object>();
        input.put("onlyBroken", Map.of("type", "boolean"));
        var trackRef = new LinkedHashMap<String, Object>();
        trackRef.put("sceneGuid", text(256));
        trackRef.put("sceneName", text(256));
        trackRef.put("trackGuid", text(256));
        trackRef.put("trackName", text(256));
        var trackRefSchema = object(trackRef, List.of("sceneGuid", "sceneName", "trackGuid", "trackName"));

        var group = new LinkedHashMap<String, Object>();
        group.put("guid", text(256));
        group.put("name", text(256));
        group.put("parentGroupGuid", nullable(text(256)));
        group.put("childEntryGuids", Map.of("type", "array", "items", text(256)));
        group.put("childGroupGuids", Map.of("type", "array", "items", text(256)));
        var groupSchema =
                object(group, List.of("guid", "name", "parentGroupGuid", "childEntryGuids", "childGroupGuids"));

        var entry = new LinkedHashMap<String, Object>();
        entry.put("guid", text(256));
        entry.put("name", text(256));
        entry.put("customName", nullable(text(256)));
        entry.put("parentGroupGuid", nullable(text(256)));
        entry.put(
                "kind",
                Map.of(
                        "enum",
                        Arrays.stream(AnimationResourceKind.values())
                                .map(Enum::name)
                                .toList()));
        entry.put("sourcePath", nullable(text(4096)));
        entry.put("valid", Map.of("type", "boolean"));
        entry.put("available", Map.of("type", "boolean"));
        entry.put("broken", Map.of("type", "boolean"));
        entry.put("referencingTracks", Map.of("type", "array", "items", trackRefSchema));
        var entrySchema = object(
                entry,
                List.of(
                        "guid",
                        "name",
                        "customName",
                        "parentGroupGuid",
                        "kind",
                        "sourcePath",
                        "valid",
                        "available",
                        "broken",
                        "referencingTracks"));

        var success = new LinkedHashMap<String, Object>();
        success.put("ok", Map.of("const", true));
        success.put("animationName", text(256));
        success.put("rootGroupGuid", nullable(text(256)));
        success.put("totalCount", integer(0, Integer.MAX_VALUE));
        success.put("brokenCount", integer(0, Integer.MAX_VALUE));
        success.put("groups", Map.of("type", "array", "items", groupSchema));
        success.put("entries", Map.of("type", "array", "items", entrySchema));
        success.put("brokenEntries", Map.of("type", "array", "items", entrySchema));
        return Map.of(
                "name",
                McpAnimationDomain.RESOURCE_READ,
                "title",
                "Read animation resource tree and broken-link diagnostics",
                "description",
                "Reads the active animation document's linked resource tree (Model, Moc3, Sound, Image, GuideImages, QTClone), referencing tracks, and broken-link diagnostics.",
                "inputSchema",
                object(input, List.of()),
                "outputSchema",
                oneOfSuccessOrError(object(
                        success,
                        List.of(
                                "ok",
                                "animationName",
                                "rootGroupGuid",
                                "totalCount",
                                "brokenCount",
                                "groups",
                                "entries",
                                "brokenEntries"))),
                "annotations",
                annotations(true, false, true));
    }

    static Map<String, Object> resourceWriteDefinition() {
        var input = new LinkedHashMap<String, Object>();
        input.put("operationId", text(128));
        input.put(
                "action",
                Map.of(
                        "enum",
                        List.of(
                                "RENAME_RESOURCE",
                                "RELINK_RESOURCE",
                                "CREATE_GROUP",
                                "RENAME_GROUP",
                                "MOVE_ENTRY",
                                "REMOVE_GROUP")));
        input.put("resourceGuid", text(256));
        input.put("groupGuid", text(256));
        input.put("entryGuid", text(256));
        input.put("parentGroupGuid", text(256));
        input.put("targetGroupGuid", text(256));
        input.put("name", text(256));
        input.put("newName", text(256));
        input.put("index", integer(-1, Integer.MAX_VALUE));
        input.put("grantId", text(128));
        return Map.of(
                "name",
                McpAnimationDomain.RESOURCE_WRITE,
                "title",
                "Mutate animation resources and groups",
                "description",
                "Renames or relinks linked animation resources and creates, renames, moves, or removes resource groups inside a single native Undo step.",
                "inputSchema",
                object(input, List.of("operationId", "action")),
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

    private static Map<String, Object> rgbaColorSchema() {
        var props = new LinkedHashMap<String, Object>();
        props.put("red", Map.of("type", "number", "minimum", 0, "maximum", 1));
        props.put("green", Map.of("type", "number", "minimum", 0, "maximum", 1));
        props.put("blue", Map.of("type", "number", "minimum", 0, "maximum", 1));
        props.put("alpha", Map.of("type", "number", "minimum", 0, "maximum", 1));
        return object(props, List.of("red", "green", "blue", "alpha"));
    }

    private static Map<String, Object> textStyleSchema() {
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
