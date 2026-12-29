package dev.turboism.plugin.mcp.domain.animation;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.McpWriteResults;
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
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationEasingPreset;
import dev.turboism.sdk.cubism.model.AnimationIncomingSegment;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationPasteKeyEntry;
import dev.turboism.sdk.cubism.model.AnimationPasteMissingParameterPolicy;
import dev.turboism.sdk.cubism.model.AnimationRetimeAnchor;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimePlan;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimePlanRequest;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimeRequest;
import dev.turboism.sdk.cubism.model.AnimationSelectionRetimeResult;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditException;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditIssue;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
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
        final boolean dryRun = optionalBoolean(args.get("dryRun"), false);
        if (dryRun) {
            try {
                final AnimationDocument document = domain.requireAnimationDocument();
                final AnimationScene scene =
                        McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
                final AnimationSelectionRetimeRequest request = parseRetimeRequest(args);
                final AnimationSelectionRetimePlan plan = scene.planSelectionRetime(request);
                return McpWriteResults.envelope(encodeRetimePlan(plan));
            } catch (RuntimeException failure) {
                return domain.error(domain.errorCode(failure));
            }
        }
        return domain.idempotentWrite(McpAnimationDomain.SELECTION_RETIME, args, () -> {
            final AnimationDocument document = domain.requireAnimationDocument();
            final AnimationScene scene =
                    McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
            final AnimationSelectionRetimeRequest request = parseRetimeRequest(args);
            try {
                final AnimationSelectionRetimeResult result = scene.retimeSelection(request);
                final Map<String, Object> out = new LinkedHashMap<>();
                out.put("ok", true);
                out.put("dryRun", false);
                out.put("operationId", requireText(args.get("operationId"), "operationId"));
                out.put("action", "retimeSelection");
                out.put("valid", true);
                out.put("anchorFrame", result.anchorFrame());
                out.put("scaleFactor", result.scaleFactor());
                out.put("fixedEnd", result.fixedEnd().name());
                out.put(
                        "affectedCount",
                        result.movedKeyframes() + result.movedMarkers() + result.movedUserDataEvents());
                out.put("affectedAttributes", result.affectedAttributes());
                out.put("movedKeyframes", result.movedKeyframes());
                out.put("movedMarkers", result.movedMarkers());
                out.put("movedUserDataEvents", result.movedUserDataEvents());
                out.put("issues", List.of());
                return McpWriteResults.envelope(out);
            } catch (AnimationTimelineEditException preflight) {
                return preflightError(preflight.issues());
            }
        });
    }

    static Map<String, Object> handleKeyframePaste(final McpAnimationDomain domain, final Map<String, Object> args) {
        final boolean dryRun = optionalBoolean(args.get("dryRun"), false);
        if (dryRun) {
            try {
                final AnimationDocument document = domain.requireAnimationDocument();
                final AnimationScene scene =
                        McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
                final AnimationBezierKeyPasteRequest request = parsePasteRequest(args);
                final AnimationBezierKeyPastePlan plan = scene.planBezierKeyPaste(request);
                return McpWriteResults.envelope(encodePastePlan(plan));
            } catch (RuntimeException failure) {
                return domain.error(domain.errorCode(failure));
            }
        }
        return domain.idempotentWrite(McpAnimationDomain.KEYFRAME_PASTE, args, () -> {
            final AnimationDocument document = domain.requireAnimationDocument();
            final AnimationScene scene =
                    McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
            final AnimationBezierKeyPasteRequest request = parsePasteRequest(args);
            try {
                final AnimationBezierKeyPasteResult result = scene.pasteKeysWithCurves(request);
                final Map<String, Object> out = new LinkedHashMap<>();
                out.put("ok", true);
                out.put("dryRun", false);
                out.put("operationId", requireText(args.get("operationId"), "operationId"));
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
                return McpWriteResults.envelope(out);
            } catch (AnimationTimelineEditException preflight) {
                return preflightError(preflight.issues());
            }
        });
    }

    private static AnimationSelectionRetimeRequest parseRetimeRequest(final Map<String, Object> args) {
        final AnimationRetimeAnchor fixedEnd = parseRetimeAnchor(args.get("fixedEnd"));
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
                : parseMissingParameterPolicy(args.get("missingParameterPolicy"));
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
            final Optional<AnimationCurveType> curveType =
                    map.get("curveType") == null ? Optional.empty() : Optional.of(parseCurveType(map.get("curveType")));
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
        final AnimationCurveType curveType =
                map.get("curveType") == null ? AnimationCurveType.BEZIER : parseCurveType(map.get("curveType"));
        final Optional<AnimationBezierHandle> prevOut =
                Optional.ofNullable(optionalHandle(map.get("previousOutHandle"), field + ".previousOutHandle"));
        final Optional<AnimationBezierHandle> inHandle =
                Optional.ofNullable(optionalHandle(map.get("inHandle"), field + ".inHandle"));
        final Optional<AnimationEasingPreset> preset = map.get("easingPreset") == null
                ? Optional.empty()
                : Optional.of(parseEasingPreset(map.get("easingPreset")));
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

    private static List<Map<String, Object>> encodeKeyframes(final List<AnimationKeyframe> keyframes) {
        final List<Map<String, Object>> list = new ArrayList<>(keyframes.size());
        for (final AnimationKeyframe kf : keyframes) {
            final Map<String, Object> m = new LinkedHashMap<>();
            m.put("frame", kf.frame());
            if (kf.value().isPresent()) {
                m.put("value", kf.value().getAsDouble());
            }
            if (kf.pointValue().isPresent()) {
                m.put("x", kf.pointValue().get().x());
                m.put("y", kf.pointValue().get().y());
            }
            kf.curveType().ifPresent(ct -> m.put("curveType", ct.name()));
            kf.inHandle().ifPresent(h -> m.put("inHandle", encodeHandle(h)));
            kf.outHandle().ifPresent(h -> m.put("outHandle", encodeHandle(h)));
            list.add(m);
        }
        return list;
    }

    private static Map<String, Object> encodeHandle(final AnimationBezierHandle h) {
        return Map.of("frame", h.frame(), "value", h.value(), "corner", h.corner());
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

    private static List<Map<String, Object>> encodeIssues(final List<AnimationTimelineEditIssue> issues) {
        final List<Map<String, Object>> list = new ArrayList<>(issues.size());
        for (final AnimationTimelineEditIssue issue : issues) {
            final Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", issue.code().name());
            m.put("trackGuid", issue.trackGuid().orElse(null));
            m.put("attributeGuid", issue.attributeGuid().orElse(null));
            m.put(
                    "sourceFrame",
                    issue.sourceFrame().isPresent() ? issue.sourceFrame().getAsInt() : null);
            m.put(
                    "targetFrame",
                    issue.targetFrame().isPresent() ? issue.targetFrame().getAsInt() : null);
            m.put("message", issue.message());
            list.add(m);
        }
        return list;
    }

    private static Map<String, Object> preflightError(final List<AnimationTimelineEditIssue> issues) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", false);
        out.put("error", "PREFLIGHT_FAILED");
        out.put("issues", encodeIssues(issues));
        return McpWriteResults.envelope(out);
    }

    private static Map<String, Object> issueSchema() {
        final Map<String, Object> props = new LinkedHashMap<>();
        props.put("code", text(64));
        props.put("trackGuid", nullable(text(256)));
        props.put("attributeGuid", nullable(text(256)));
        props.put("sourceFrame", nullable(integer(Integer.MIN_VALUE, Integer.MAX_VALUE)));
        props.put("targetFrame", nullable(integer(Integer.MIN_VALUE, Integer.MAX_VALUE)));
        props.put("message", text(512));
        return object(props, List.of("code", "message"));
    }

    private static Map<String, Object> handleSchema() {
        final Map<String, Object> props = new LinkedHashMap<>();
        props.put("frame", Map.of("type", "number"));
        props.put("value", Map.of("type", "number"));
        props.put("corner", Map.of("type", "boolean"));
        return object(props, List.of("frame", "value", "corner"));
    }

    private static Map<String, Object> oneOfSuccessOrPreflightError(final Map<String, Object> success) {
        final Map<String, Object> errProps = new LinkedHashMap<>();
        errProps.put("ok", Map.of("const", false));
        errProps.put("error", text(128));
        errProps.put("issues", Map.of("type", "array", "items", issueSchema()));
        return Map.of("type", "object", "oneOf", List.of(success, object(errProps, List.of("ok", "error"))));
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
                presets.put(startFrame, parseEasingPreset(pe.getValue()));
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

    private static AnimationRetimeAnchor parseRetimeAnchor(final Object raw) {
        final String text = requireText(raw, "fixedEnd").toUpperCase(Locale.ROOT);
        try {
            return AnimationRetimeAnchor.valueOf(text);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Unsupported fixedEnd: " + raw, ex);
        }
    }

    private static AnimationPasteMissingParameterPolicy parseMissingParameterPolicy(final Object raw) {
        final String text = requireText(raw, "missingParameterPolicy").toUpperCase(Locale.ROOT);
        try {
            return AnimationPasteMissingParameterPolicy.valueOf(text);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Unsupported missingParameterPolicy: " + raw, ex);
        }
    }

    private static AnimationCurveType parseCurveType(final Object raw) {
        final String text = requireText(raw, "curveType").toUpperCase(Locale.ROOT);
        try {
            return AnimationCurveType.valueOf(text);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Unsupported curveType: " + raw, ex);
        }
    }

    private static AnimationEasingPreset parseEasingPreset(final Object raw) {
        final String text = requireText(raw, "easingPreset").toUpperCase(Locale.ROOT);
        try {
            return AnimationEasingPreset.valueOf(text);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Unsupported easingPreset: " + raw, ex);
        }
    }

    private static String optionalText(final Object raw) {
        if (raw == null) {
            return null;
        }
        final String text = String.valueOf(raw).trim();
        return text.isEmpty() ? null : text;
    }

    private static String requireText(final Object raw, final String field) {
        final String text = optionalText(raw);
        if (text == null) {
            throw new IllegalArgumentException(field + " must be a non-empty string");
        }
        return text;
    }

    private static int requireInt(final Object raw, final String field) {
        if (raw instanceof Integer i) {
            return i;
        }
        if (raw instanceof Number n && Math.rint(n.doubleValue()) == n.doubleValue()) {
            return n.intValue();
        }
        throw new IllegalArgumentException(field + " must be an integer");
    }

    private static double requireDouble(final Object raw, final String field) {
        if (raw instanceof Number n && Double.isFinite(n.doubleValue())) {
            return n.doubleValue();
        }
        throw new IllegalArgumentException(field + " must be a finite number");
    }

    private static boolean optionalBoolean(final Object raw, final boolean defaultValue) {
        if (raw == null) {
            return defaultValue;
        }
        if (raw instanceof Boolean b) {
            return b;
        }
        throw new IllegalArgumentException("Expected boolean value");
    }
}
