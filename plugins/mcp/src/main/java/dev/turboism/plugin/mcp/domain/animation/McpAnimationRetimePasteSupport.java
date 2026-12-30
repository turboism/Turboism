package dev.turboism.plugin.mcp.domain.animation;

import static dev.turboism.plugin.mcp.domain.animation.McpAnimationSchemaHelpers.*;
import static dev.turboism.plugin.mcp.domain.animation.McpAnimationValueCodec.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPastePlan;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPastePlanRequest;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPasteRequest;
import dev.turboism.sdk.cubism.model.AnimationBezierKeyPasteResult;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationEasingPreset;
import dev.turboism.sdk.cubism.model.AnimationIncomingSegment;
import dev.turboism.sdk.cubism.model.AnimationPasteKeyEntry;
import dev.turboism.sdk.cubism.model.AnimationPasteMissingParameterPolicy;
import dev.turboism.sdk.cubism.model.AnimationRetimeAnchor;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimePlan;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimePlanRequest;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimeRequest;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimeResult;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Schemas, request parsers, and dry-run/write handlers for
 * {@link McpAnimationDomain#SELECTION_RETIME} and {@link McpAnimationDomain#KEYFRAME_PASTE}.
 */
final class McpAnimationRetimePasteSupport {

    private static final List<String> CURVE_TYPES = List.of("LINEAR", "BEZIER", "SMOOTH", "STEP", "INVERSE_STEP");

    static McpRegisteredTool selectionRetimeTool(
            final McpAnimationDomain domain,
            final McpExecutionBridge execution,
            final List<String> allReviewedVersions) {
        return McpRegisteredTool.typed(
                selectionRetimeDefinition(),
                McpOperationEffect.UNDOABLE_WRITE,
                McpExecutionAffinity.UI_THREAD,
                false,
                McpVersionSupport.exact(
                        "cubism.editor-model.animation-timeline.write",
                        allReviewedVersions,
                        List.of(
                                McpVersionSupport.OperationSupport.available(
                                        "animation_selection_retime",
                                        McpOperationEffect.UNDOABLE_WRITE,
                                        false,
                                        McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                        allReviewedVersions,
                                        "Atomically retimes an explicit multi-track selection of keyframes, markers, and user-data events in a single Undo transaction, with dryRun preview."))),
                execution,
                args -> handleSelectionRetime(domain, args));
    }

    static McpRegisteredTool keyframePasteTool(
            final McpAnimationDomain domain,
            final McpExecutionBridge execution,
            final List<String> allReviewedVersions) {
        return McpRegisteredTool.typed(
                keyframePasteDefinition(),
                McpOperationEffect.UNDOABLE_WRITE,
                McpExecutionAffinity.UI_THREAD,
                false,
                McpVersionSupport.exact(
                        "cubism.editor-model.animation-timeline.write",
                        allReviewedVersions,
                        List.of(
                                McpVersionSupport.OperationSupport.available(
                                        "animation_keyframe_paste",
                                        McpOperationEffect.UNDOABLE_WRITE,
                                        false,
                                        McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                        allReviewedVersions,
                                        "Atomically pastes keyframes with Bezier segments or easing presets at an offset, auto-creating or activating missing parameter attributes, with dryRun preview."))),
                execution,
                args -> handleKeyframePaste(domain, args));
    }

    private static final List<String> EASING_PRESETS = List.of(
            "LINEAR",
            "SINE_IN",
            "SINE_OUT",
            "SINE_IN_OUT",
            "QUAD_IN",
            "QUAD_OUT",
            "QUAD_IN_OUT",
            "CUBIC_IN",
            "CUBIC_OUT",
            "CUBIC_IN_OUT",
            "QUART_IN",
            "QUART_OUT",
            "QUART_IN_OUT",
            "QUINT_IN",
            "QUINT_OUT",
            "QUINT_IN_OUT",
            "EXPO_IN",
            "EXPO_OUT",
            "EXPO_IN_OUT",
            "CIRC_IN",
            "CIRC_OUT",
            "CIRC_IN_OUT",
            "BACK_IN",
            "BACK_OUT",
            "BACK_IN_OUT");
    private static final List<String> RETIME_ANCHORS = List.of("EARLIEST", "LATEST");
    private static final List<String> MISSING_PARAM_POLICIES =
            List.of("AUTO_CREATE_OR_ACTIVATE", "SKIP_UNDEFINED_PARAMETER", "FAIL_ON_MISSING_ATTRIBUTE");

    private McpAnimationRetimePasteSupport() {}

    static Map<String, Object> selectionRetimeDefinition() {
        final Map<String, Object> input = new LinkedHashMap<>();
        input.put("operationId", text(128));
        input.put("dryRun", Map.of("type", "boolean"));
        input.put("sceneGuid", text(256));
        input.put("fixedEnd", Map.of("enum", RETIME_ANCHORS));
        input.put("scaleFactor", Map.of("type", "number", "exclusiveMinimum", 0));
        input.put(
                "selectedKeyframesByAttributeGuid",
                Map.of(
                        "type",
                        "object",
                        "additionalProperties",
                        Map.of("type", "array", "items", integer(Integer.MIN_VALUE, Integer.MAX_VALUE))));
        input.put(
                "selectedMarkerFrames",
                Map.of("type", "array", "items", integer(Integer.MIN_VALUE, Integer.MAX_VALUE)));
        input.put(
                "selectedUserDataEventFramesByTrackGuid",
                Map.of(
                        "type",
                        "object",
                        "additionalProperties",
                        Map.of("type", "array", "items", integer(Integer.MIN_VALUE, Integer.MAX_VALUE))));
        input.put(
                "intervalPresetsByAttributeGuid",
                Map.of(
                        "type",
                        "object",
                        "additionalProperties",
                        Map.of("type", "object", "additionalProperties", Map.of("enum", EASING_PRESETS))));

        final Map<String, Object> success = new LinkedHashMap<>();
        success.put("ok", Map.of("const", true));
        success.put("dryRun", Map.of("type", "boolean"));
        success.put("operationId", nullable(text(128)));
        success.put("action", text(64));
        success.put("valid", Map.of("type", "boolean"));
        success.put("anchorFrame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        success.put("scaleFactor", Map.of("type", "number"));
        success.put("fixedEnd", Map.of("enum", RETIME_ANCHORS));
        success.put("affectedCount", integer(0, Integer.MAX_VALUE));
        success.put("affectedAttributes", integer(0, Integer.MAX_VALUE));
        success.put("movedKeyframes", integer(0, Integer.MAX_VALUE));
        success.put("movedMarkers", integer(0, Integer.MAX_VALUE));
        success.put("movedUserDataEvents", integer(0, Integer.MAX_VALUE));
        success.put("attributePlans", Map.of("type", "array", "items", Map.of("type", "object")));
        success.put("markerMoves", Map.of("type", "array", "items", Map.of("type", "object")));
        success.put("userDataEventMoves", Map.of("type", "array", "items", Map.of("type", "object")));
        success.put("issues", Map.of("type", "array", "items", issueSchema()));

        return Map.of(
                "name",
                McpAnimationDomain.SELECTION_RETIME,
                "title",
                "Retime selected animation keyframes, markers, and user-data events",
                "description",
                "Atomically scales an explicit multi-track subset of keyframes, scene markers, and track user-data events around the EARLIEST or LATEST anchor with Bezier handle scaling/preset recomputation and full collision/bounds/lock/monotonicity preflight. Set dryRun=true for a read-only preview.",
                "inputSchema",
                object(input, List.of("fixedEnd", "scaleFactor")),
                "outputSchema",
                oneOfSuccessOrPreflightError(object(success, List.of("ok", "dryRun", "action", "valid"))),
                "annotations",
                Map.of(
                        "readOnlyHint",
                        false,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        true,
                        "openWorldHint",
                        false));
    }

    static Map<String, Object> keyframePasteDefinition() {
        final Map<String, Object> incomingProps = new LinkedHashMap<>();
        incomingProps.put("curveType", Map.of("enum", CURVE_TYPES));
        incomingProps.put("previousOutHandle", handleSchema());
        incomingProps.put("inHandle", handleSchema());
        incomingProps.put("easingPreset", Map.of("enum", EASING_PRESETS));
        incomingProps.put("restrictedThirds", Map.of("type", "boolean"));

        final Map<String, Object> entryProps = new LinkedHashMap<>();
        entryProps.put("trackGuid", text(256));
        entryProps.put("attributeGuid", text(256));
        entryProps.put("parameterId", text(256));
        entryProps.put("sourceFrame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        entryProps.put("value", Map.of("type", "number"));
        entryProps.put("x", Map.of("type", "number"));
        entryProps.put("y", Map.of("type", "number"));
        entryProps.put("curveType", Map.of("enum", CURVE_TYPES));
        entryProps.put("outHandle", handleSchema());
        entryProps.put("forceFixSmoothHandle", Map.of("type", "boolean"));
        entryProps.put("incomingSegment", object(incomingProps, List.of()));

        final Map<String, Object> input = new LinkedHashMap<>();
        input.put("operationId", text(128));
        input.put("dryRun", Map.of("type", "boolean"));
        input.put("sceneGuid", text(256));
        input.put("offsetFrame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        input.put("replaceExistingInRange", Map.of("type", "boolean"));
        input.put("missingParameterPolicy", Map.of("enum", MISSING_PARAM_POLICIES));
        input.put(
                "entries",
                Map.of(
                        "type",
                        "array",
                        "maxItems",
                        AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS,
                        "items",
                        object(entryProps, List.of("trackGuid", "sourceFrame"))));

        final Map<String, Object> success = new LinkedHashMap<>();
        success.put("ok", Map.of("const", true));
        success.put("dryRun", Map.of("type", "boolean"));
        success.put("operationId", nullable(text(128)));
        success.put("action", text(64));
        success.put("valid", Map.of("type", "boolean"));
        success.put("offsetFrame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        success.put("affectedCount", integer(0, Integer.MAX_VALUE));
        success.put("affectedAttributes", integer(0, Integer.MAX_VALUE));
        success.put("writtenKeyframes", integer(0, Integer.MAX_VALUE));
        success.put("createdAttributes", integer(0, Integer.MAX_VALUE));
        success.put("activatedAttributes", integer(0, Integer.MAX_VALUE));
        success.put("unmatchedParameters", Map.of("type", "array", "items", Map.of("type", "object")));
        success.put("attributePlans", Map.of("type", "array", "items", Map.of("type", "object")));
        success.put("issues", Map.of("type", "array", "items", issueSchema()));

        return Map.of(
                "name",
                McpAnimationDomain.KEYFRAME_PASTE,
                "title",
                "Paste animation keyframes with Bezier segments at a frame offset",
                "description",
                "Atomically pastes keyframes with incoming Bezier segments or easing presets at a signed frame offset, auto-creating or activating missing Live2D parameter attributes on model tracks with range/bounds/monotonicity preflight. Set dryRun=true for a read-only preview.",
                "inputSchema",
                object(input, List.of("offsetFrame", "entries")),
                "outputSchema",
                oneOfSuccessOrPreflightError(object(success, List.of("ok", "dryRun", "action", "valid"))),
                "annotations",
                Map.of(
                        "readOnlyHint",
                        false,
                        "destructiveHint",
                        false,
                        "idempotentHint",
                        true,
                        "openWorldHint",
                        false));
    }

    static Map<String, Object> handleSelectionRetime(final McpAnimationDomain domain, final Map<String, Object> args) {
        return domain.executeTimelineEdit(
                McpAnimationDomain.SELECTION_RETIME,
                args,
                McpAnimationRetimePasteSupport::parseRetimeRequest,
                (scene, request) -> encodeRetimePlan(scene.planSelectionRetime(request)),
                (scene, request) -> encodeRetimeResult(
                        scene.retimeSelection(request), requireText(args.get("operationId"), "operationId")));
    }

    static Map<String, Object> handleKeyframePaste(final McpAnimationDomain domain, final Map<String, Object> args) {
        return domain.executeTimelineEdit(
                McpAnimationDomain.KEYFRAME_PASTE,
                args,
                McpAnimationRetimePasteSupport::parsePasteRequest,
                (scene, request) -> encodePastePlan(scene.planBezierKeyPaste(request)),
                (scene, request) -> encodePasteResult(
                        scene.pasteKeysWithCurves(request), requireText(args.get("operationId"), "operationId")));
    }

    private static Map<String, Object> encodeRetimeResult(
            final AnimationSelectionRetimeResult result, final String operationId) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("dryRun", false);
        out.put("operationId", operationId);
        out.put("action", "retimeSelection");
        out.put("valid", true);
        out.put("anchorFrame", result.anchorFrame());
        out.put("scaleFactor", result.scaleFactor());
        out.put("fixedEnd", result.fixedEnd().name());
        out.put("affectedCount", result.movedKeyframes() + result.movedMarkers() + result.movedUserDataEvents());
        out.put("affectedAttributes", result.affectedAttributes());
        out.put("movedKeyframes", result.movedKeyframes());
        out.put("movedMarkers", result.movedMarkers());
        out.put("movedUserDataEvents", result.movedUserDataEvents());
        out.put("issues", List.of());
        return out;
    }

    private static Map<String, Object> encodePasteResult(
            final AnimationBezierKeyPasteResult result, final String operationId) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("dryRun", false);
        out.put("operationId", operationId);
        out.put("action", "pasteKeys");
        out.put("valid", true);
        out.put("offsetFrame", result.offsetFrame());
        out.put("affectedCount", result.writtenKeyframes());
        out.put("affectedAttributes", result.affectedAttributes());
        out.put("writtenKeyframes", result.writtenKeyframes());
        out.put("createdAttributes", result.createdAttributes());
        out.put("activatedAttributes", result.activatedAttributes());
        out.put("unmatchedParameters", encodeUnmatchedParameters(result.unmatchedParameters()));
        out.put("issues", List.of());
        return out;
    }

    private static AnimationSelectionRetimeRequest parseRetimeRequest(final Map<String, Object> args) {
        final AnimationRetimeAnchor fixedEnd = parseEnum(args.get("fixedEnd"), AnimationRetimeAnchor.class, "fixedEnd");
        final double scaleFactor = requireDouble(args.get("scaleFactor"), "scaleFactor");
        final Map<String, List<Integer>> selectedKeyframes =
                parseFrameListMap(args.get("selectedKeyframesByAttributeGuid"), "selectedKeyframesByAttributeGuid");
        final List<Integer> selectedMarkers = parseFrameList(args.get("selectedMarkerFrames"), "selectedMarkerFrames");
        final Map<String, List<Integer>> selectedUserData = parseFrameListMap(
                args.get("selectedUserDataEventFramesByTrackGuid"), "selectedUserDataEventFramesByTrackGuid");
        final Map<String, Map<Integer, AnimationEasingPreset>> intervalPresets =
                parseIntervalPresets(args.get("intervalPresetsByAttributeGuid"));
        int totalSelected = selectedMarkers.size();
        for (final List<Integer> frames : selectedKeyframes.values()) {
            totalSelected += frames.size();
        }
        for (final List<Integer> frames : selectedUserData.values()) {
            totalSelected += frames.size();
        }
        if (totalSelected > AnimationSelectionRetimePlanRequest.MAX_SELECTED_ELEMENTS) {
            throw new IllegalArgumentException("selected elements (" + totalSelected + ") exceeds maximum of "
                    + AnimationSelectionRetimePlanRequest.MAX_SELECTED_ELEMENTS);
        }
        return new AnimationSelectionRetimeRequest(
                selectedKeyframes, selectedMarkers, selectedUserData, fixedEnd, scaleFactor, intervalPresets);
    }

    private static AnimationBezierKeyPasteRequest parsePasteRequest(final Map<String, Object> args) {
        final int offsetFrame = requireInt(args.get("offsetFrame"), "offsetFrame");
        final boolean replaceExisting = optionalBoolean(args.get("replaceExistingInRange"), false);
        final AnimationPasteMissingParameterPolicy policy = args.get("missingParameterPolicy") == null
                ? AnimationPasteMissingParameterPolicy.AUTO_CREATE_OR_ACTIVATE
                : parseEnum(
                        args.get("missingParameterPolicy"),
                        AnimationPasteMissingParameterPolicy.class,
                        "missingParameterPolicy");
        final Object rawEntries = args.get("entries");
        if (!(rawEntries instanceof List<?> list)) {
            throw new IllegalArgumentException("entries must be an array");
        }
        if (list.size() > AnimationBezierKeyPastePlanRequest.MAX_ENTRIES) {
            throw new IllegalArgumentException("entries size (" + list.size() + ") exceeds maximum of "
                    + AnimationBezierKeyPastePlanRequest.MAX_ENTRIES);
        }
        final List<AnimationPasteKeyEntry> entries = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            final Object item = list.get(i);
            if (!(item instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("entries[" + i + "] must be an object");
            }
            final String prefix = "entries[" + i + "]";
            final String trackGuid = requireText(map.get("trackGuid"), prefix + ".trackGuid");
            final String attributeGuid = optionalText(map.get("attributeGuid"));
            final String parameterId = optionalText(map.get("parameterId"));
            final int sourceFrame = requireInt(map.get("sourceFrame"), prefix + ".sourceFrame");
            final Optional<AnimationCurveType> curveType = map.get("curveType") == null
                    ? Optional.empty()
                    : Optional.of(parseEnum(map.get("curveType"), AnimationCurveType.class, "curveType"));
            final Optional<AnimationIncomingSegment> incoming = map.get("incomingSegment") == null
                    ? Optional.empty()
                    : Optional.of(parseIncomingSegment(map.get("incomingSegment"), prefix + ".incomingSegment"));

            final boolean hasValue = map.get("value") != null;
            final boolean hasPoint = map.get("x") != null || map.get("y") != null;
            if (hasValue == hasPoint) {
                throw new IllegalArgumentException(prefix + " must specify either scalar 'value' or point 'x' and 'y'");
            }
            final Optional<String> attrOpt = Optional.ofNullable(attributeGuid);
            final Optional<ParameterId> paramOpt =
                    parameterId == null ? Optional.empty() : Optional.of(new ParameterId(parameterId));
            final Optional<AnimationBezierHandle> outHandleOpt =
                    Optional.ofNullable(optionalHandle(map.get("outHandle"), prefix + ".outHandle"));
            final Optional<Boolean> forceSmoothOpt = map.get("forceFixSmoothHandle") == null
                    ? Optional.empty()
                    : Optional.of(optionalBoolean(map.get("forceFixSmoothHandle"), false));
            if (hasValue) {
                final double value = requireDouble(map.get("value"), prefix + ".value");
                entries.add(new AnimationPasteKeyEntry(
                        trackGuid,
                        attrOpt,
                        paramOpt,
                        sourceFrame,
                        java.util.OptionalDouble.of(value),
                        Optional.empty(),
                        incoming,
                        curveType,
                        outHandleOpt,
                        forceSmoothOpt));
            } else {
                final float x = (float) requireDouble(map.get("x"), prefix + ".x");
                final float y = (float) requireDouble(map.get("y"), prefix + ".y");
                entries.add(new AnimationPasteKeyEntry(
                        trackGuid,
                        attrOpt,
                        paramOpt,
                        sourceFrame,
                        java.util.OptionalDouble.empty(),
                        Optional.of(new dev.turboism.sdk.cubism.model.Point2(x, y)),
                        incoming,
                        curveType,
                        outHandleOpt,
                        forceSmoothOpt));
            }
        }
        return new AnimationBezierKeyPasteRequest(entries, offsetFrame, replaceExisting, policy);
    }

    private static AnimationIncomingSegment parseIncomingSegment(final Object raw, final String field) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(field + " must be an object");
        }
        final AnimationCurveType curveType = map.get("curveType") == null
                ? AnimationCurveType.BEZIER
                : parseEnum(map.get("curveType"), AnimationCurveType.class, "curveType");
        final Optional<AnimationBezierHandle> prevOut =
                Optional.ofNullable(optionalHandle(map.get("previousOutHandle"), field + ".previousOutHandle"));
        final Optional<AnimationBezierHandle> inHandle =
                Optional.ofNullable(optionalHandle(map.get("inHandle"), field + ".inHandle"));
        final Optional<AnimationEasingPreset> preset = map.get("easingPreset") == null
                ? Optional.empty()
                : Optional.of(parseEnum(map.get("easingPreset"), AnimationEasingPreset.class, "easingPreset"));
        final boolean restrictedThirds = optionalBoolean(map.get("restrictedThirds"), false);
        return new AnimationIncomingSegment(curveType, preset, prevOut, inHandle, restrictedThirds);
    }

    private static Map<String, Object> encodeRetimePlan(final AnimationSelectionRetimePlan plan) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("dryRun", true);
        out.put("operationId", null);
        out.put("action", "retimeSelection");
        out.put("valid", plan.isValid());
        out.put("anchorFrame", plan.anchorFrame());
        out.put("scaleFactor", plan.scaleFactor());
        out.put("fixedEnd", plan.fixedEnd().name());
        out.put("affectedCount", plan.totalMovedKeyframes() + plan.totalMovedEvents());
        out.put("affectedAttributes", plan.attributePlans().size());
        out.put("movedKeyframes", plan.totalMovedKeyframes());
        out.put("movedMarkers", plan.markerMoves().size());
        out.put("movedUserDataEvents", plan.userDataEventMoves().size());

        final List<Map<String, Object>> attrPlans = new ArrayList<>();
        for (final AnimationSelectionRetimePlan.AttributePlan ap : plan.attributePlans()) {
            final Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("trackGuid", ap.trackGuid());
            entry.put("attributeGuid", ap.attributeGuid());
            entry.put("kind", ap.kind().name());
            entry.put("movedKeyframes", ap.movedKeyframes());
            entry.put("framesToRemove", ap.framesToRemove());
            entry.put("resultingKeyframes", encodeKeyframes(ap.resultingKeyframes()));
            attrPlans.add(entry);
        }
        out.put("attributePlans", attrPlans);

        final List<Map<String, Object>> markers = new ArrayList<>();
        for (final AnimationSelectionRetimePlan.EventMove m : plan.markerMoves()) {
            markers.add(Map.of("sourceFrame", m.sourceFrame(), "targetFrame", m.targetFrame(), "label", m.label()));
        }
        out.put("markerMoves", markers);

        final List<Map<String, Object>> userData = new ArrayList<>();
        for (final AnimationSelectionRetimePlan.TrackEventMove m : plan.userDataEventMoves()) {
            userData.add(Map.of(
                    "trackGuid",
                    m.trackGuid(),
                    "sourceFrame",
                    m.sourceFrame(),
                    "targetFrame",
                    m.targetFrame(),
                    "value",
                    m.value()));
        }
        out.put("userDataEventMoves", userData);
        out.put("issues", encodeIssues(plan.issues()));
        return out;
    }

    private static Map<String, Object> encodePastePlan(final AnimationBezierKeyPastePlan plan) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("dryRun", true);
        out.put("operationId", null);
        out.put("action", "pasteKeys");
        out.put("valid", plan.isValid());
        out.put("offsetFrame", plan.offsetFrame());
        out.put("affectedCount", plan.totalWrittenKeyframes());
        out.put("affectedAttributes", plan.attributePlans().size());
        out.put("writtenKeyframes", plan.totalWrittenKeyframes());
        out.put("createdAttributes", plan.createdAttributes());
        out.put("activatedAttributes", plan.activatedAttributes());
        out.put("unmatchedParameters", encodeUnmatchedParameters(plan.unmatchedParameters()));

        final List<Map<String, Object>> attrPlans = new ArrayList<>();
        for (final AnimationBezierKeyPastePlan.AttributePastePlan ap : plan.attributePlans()) {
            final Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("trackGuid", ap.trackGuid());
            entry.put("attributeGuid", ap.attributeGuid().orElse(null));
            entry.put("parameterId", ap.parameterId().map(ParameterId::value).orElse(null));
            entry.put("kind", ap.kind().name());
            entry.put("requiresAttributeCreation", ap.requiresAttributeCreation());
            entry.put("requiresAttributeActivation", ap.requiresAttributeActivation());
            entry.put("framesToRemove", ap.framesToRemove());
            entry.put("keyframesToWrite", encodeKeyframes(ap.keyframesToWrite()));
            attrPlans.add(entry);
        }
        out.put("attributePlans", attrPlans);
        out.put("issues", encodeIssues(plan.issues()));
        return out;
    }

    private static List<Map<String, Object>> encodeUnmatchedParameters(
            final List<AnimationBezierKeyPastePlan.UnmatchedParameter> unmatched) {
        final List<Map<String, Object>> list = new ArrayList<>(unmatched.size());
        for (final AnimationBezierKeyPastePlan.UnmatchedParameter u : unmatched) {
            list.add(Map.of(
                    "trackGuid", u.trackGuid(), "parameterId", u.parameterId().value(), "reason", u.reason()));
        }
        return list;
    }

    private static Map<String, List<Integer>> parseFrameListMap(final Object raw, final String field) {
        if (raw == null) {
            return Map.of();
        }
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(field + " must be an object");
        }
        final Map<String, List<Integer>> out = new LinkedHashMap<>();
        for (final Map.Entry<?, ?> entry : map.entrySet()) {
            final String key = requireText(entry.getKey(), field + " key");
            out.put(key, parseFrameList(entry.getValue(), field + "." + key));
        }
        return out;
    }

    private static List<Integer> parseFrameList(final Object raw, final String field) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException(field + " must be an array");
        }
        final List<Integer> out = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            out.add(requireInt(list.get(i), field + "[" + i + "]"));
        }
        return out;
    }

    private static Map<String, Map<Integer, AnimationEasingPreset>> parseIntervalPresets(final Object raw) {
        if (raw == null) {
            return Map.of();
        }
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("intervalPresetsByAttributeGuid must be an object");
        }
        final Map<String, Map<Integer, AnimationEasingPreset>> out = new LinkedHashMap<>();
        for (final Map.Entry<?, ?> entry : map.entrySet()) {
            final String attrGuid = requireText(entry.getKey(), "intervalPresetsByAttributeGuid key");
            if (!(entry.getValue() instanceof Map<?, ?> inner)) {
                throw new IllegalArgumentException("intervalPresetsByAttributeGuid." + attrGuid + " must be an object");
            }
            final Map<Integer, AnimationEasingPreset> presets = new LinkedHashMap<>();
            for (final Map.Entry<?, ?> pe : inner.entrySet()) {
                final int startFrame;
                try {
                    startFrame = Integer.parseInt(String.valueOf(pe.getKey()).trim());
                } catch (NumberFormatException ex) {
                    throw new IllegalArgumentException(
                            "intervalPresetsByAttributeGuid." + attrGuid + " key must be an integer frame", ex);
                }
                presets.put(startFrame, parseEnum(pe.getValue(), AnimationEasingPreset.class, "easingPreset"));
            }
            out.put(attrGuid, presets);
        }
        return out;
    }

    private static AnimationBezierHandle optionalHandle(final Object raw, final String field) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(field + " must be an object");
        }
        final float frame = (float) requireDouble(map.get("frame"), field + ".frame");
        final double value = requireDouble(map.get("value"), field + ".value");
        final boolean corner = optionalBoolean(map.get("corner"), false);
        return new AnimationBezierHandle(frame, value, corner);
    }
}
