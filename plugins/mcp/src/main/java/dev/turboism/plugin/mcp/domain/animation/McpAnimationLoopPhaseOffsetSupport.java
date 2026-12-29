package dev.turboism.plugin.mcp.domain.animation;

import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.support.McpWriteResults;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetPlan;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetPlanRequest;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetRequest;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetResult;
import dev.turboism.sdk.cubism.animation.AnimationLoopUnclosedPolicy;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationCurveTools;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditException;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditIssue;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * Schema, request parser, and dry-run/write handler for
 * {@link McpAnimationDomain#LOOP_PHASE_OFFSET}.
 */
final class McpAnimationLoopPhaseOffsetSupport {

    private static final List<String> UNCLOSED_POLICIES = List.of("FAIL", "AUTO_CLOSE");
    private static final List<String> LOOP_ANCHORS = List.of("MATCH_START", "MATCH_END", "AVERAGE");

    private McpAnimationLoopPhaseOffsetSupport() {}

    static McpRegisteredTool keyframeBatchWriteTool(
            final McpExecutionBridge execution,
            final List<String> allReviewedVersions,
            final Function<Map<String, Object>, Map<String, Object>> handler) {
        return McpRegisteredTool.typed(
                McpAnimationSchemas.keyframeBatchWriteDefinition(),
                McpOperationEffect.UNDOABLE_WRITE,
                McpExecutionAffinity.UI_THREAD,
                false,
                McpVersionSupport.exact(
                        "cubism.editor-model.animation-timeline.write",
                        allReviewedVersions,
                        List.of(
                                McpVersionSupport.OperationSupport.available(
                                        "animation_keyframe_batch_write",
                                        McpOperationEffect.UNDOABLE_WRITE,
                                        false,
                                        McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                        allReviewedVersions,
                                        "Atomically applies up to 4096 multi-track keyframe, curve type, Bezier handle, easing preset, handle tidying, and frame-step operations in a single scene Undo transaction."))),
                execution,
                handler::apply);
    }

    static McpRegisteredTool loopPhaseOffsetTool(
            final McpAnimationDomain domain,
            final McpExecutionBridge execution,
            final List<String> allReviewedVersions) {
        return McpRegisteredTool.typed(
                loopPhaseOffsetDefinition(),
                McpOperationEffect.UNDOABLE_WRITE,
                McpExecutionAffinity.UI_THREAD,
                false,
                McpVersionSupport.exact(
                        "cubism.editor-model.animation-timeline.write",
                        allReviewedVersions,
                        List.of(
                                McpVersionSupport.OperationSupport.available(
                                        "animation_loop_phase_offset",
                                        McpOperationEffect.UNDOABLE_WRITE,
                                        false,
                                        McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                                        allReviewedVersions,
                                        "Atomically shifts cyclic loop keyframes with analytical de Casteljau Bezier subdivision and optional per-attribute cascade offsets in a single Undo transaction, with dryRun preview."))),
                execution,
                args -> handleLoopPhaseOffset(domain, args));
    }

    static Map<String, Object> loopPhaseOffsetDefinition() {
        final Map<String, Object> input = new LinkedHashMap<>();
        input.put("operationId", text(128));
        input.put("dryRun", Map.of("type", "boolean"));
        input.put("sceneGuid", text(256));
        input.put("loopStartFrame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        input.put("loopEndFrame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        input.put(
                "attributeGuids",
                Map.of(
                        "type",
                        "array",
                        "minItems",
                        1,
                        "maxItems",
                        AnimationCyclicPhaseOffsetPlanRequest.MAX_TARGET_ATTRIBUTES,
                        "items",
                        text(256)));
        input.put("basePhaseOffsetFrames", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        input.put("cascadeStepFrames", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        input.put("unclosedLoopPolicy", Map.of("enum", UNCLOSED_POLICIES));
        input.put("autoCloseAnchor", Map.of("enum", LOOP_ANCHORS));

        final Map<String, Object> success = new LinkedHashMap<>();
        success.put("ok", Map.of("const", true));
        success.put("dryRun", Map.of("type", "boolean"));
        success.put("operationId", nullable(text(128)));
        success.put("action", text(64));
        success.put("valid", Map.of("type", "boolean"));
        success.put("loopStartFrame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        success.put("loopEndFrame", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        success.put("basePhaseOffsetFrames", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        success.put("cascadeStepFrames", integer(Integer.MIN_VALUE, Integer.MAX_VALUE));
        success.put("affectedCount", integer(0, Integer.MAX_VALUE));
        success.put("affectedAttributes", integer(0, Integer.MAX_VALUE));
        success.put("movedKeyframes", integer(0, Integer.MAX_VALUE));
        success.put("boundaryKeyframesInserted", integer(0, Integer.MAX_VALUE));
        success.put("attributeSummaries", Map.of("type", "array", "items", Map.of("type", "object")));
        success.put("issues", Map.of("type", "array", "items", issueSchema()));

        return Map.of(
                "name",
                McpAnimationDomain.LOOP_PHASE_OFFSET,
                "title",
                "Apply cyclic loop phase offset with analytical Bezier splitting",
                "description",
                "Atomically shifts cyclic loop animation curves inside [loopStartFrame, loopEndFrame] using analytical de Casteljau cubic Bezier subdivision and wrapping, supporting multi-attribute follow-through cascades (basePhaseOffsetFrames + index * cascadeStepFrames), C1 seam continuity reporting, and single-Undo commit. Set dryRun=true for a read-only preview.",
                "inputSchema",
                object(input, List.of("loopStartFrame", "loopEndFrame", "attributeGuids", "basePhaseOffsetFrames")),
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

    static Map<String, Object> handleLoopPhaseOffset(final McpAnimationDomain domain, final Map<String, Object> args) {
        final boolean dryRun = optionalBoolean(args.get("dryRun"), false);
        if (dryRun) {
            try {
                final AnimationDocument document = domain.requireAnimationDocument();
                final AnimationScene scene =
                        McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
                final AnimationCyclicPhaseOffsetRequest request = parseRequest(args);
                final AnimationCyclicPhaseOffsetPlan plan = scene.planCyclicPhaseOffset(request);
                return McpWriteResults.envelope(encodePlan(plan));
            } catch (RuntimeException failure) {
                return domain.error(domain.errorCode(failure));
            }
        }
        return domain.idempotentWrite(McpAnimationDomain.LOOP_PHASE_OFFSET, args, () -> {
            final AnimationDocument document = domain.requireAnimationDocument();
            final AnimationScene scene =
                    McpAnimationProjection.resolveScene(document, optionalText(args.get("sceneGuid")));
            final AnimationCyclicPhaseOffsetRequest request = parseRequest(args);
            try {
                final AnimationCyclicPhaseOffsetResult result = scene.applyCyclicPhaseOffset(request);
                final Map<String, Object> out = new LinkedHashMap<>();
                out.put("ok", true);
                out.put("dryRun", false);
                out.put("operationId", requireText(args.get("operationId"), "operationId"));
                out.put("action", "cyclicPhaseOffset");
                out.put("valid", true);
                out.put("loopStartFrame", result.loopStartFrame());
                out.put("loopEndFrame", result.loopEndFrame());
                out.put("basePhaseOffsetFrames", result.basePhaseOffsetFrames());
                out.put("cascadeStepFrames", result.cascadeStepFrames());
                out.put("affectedCount", result.movedKeyframes() + result.boundaryKeyframesInserted());
                out.put("affectedAttributes", result.affectedAttributes());
                out.put("movedKeyframes", result.movedKeyframes());
                out.put("boundaryKeyframesInserted", result.boundaryKeyframesInserted());
                final List<Map<String, Object>> summaries = new ArrayList<>();
                for (final AnimationCyclicPhaseOffsetResult.AttributeSummary s : result.attributeSummaries()) {
                    final Map<String, Object> item = new LinkedHashMap<>();
                    item.put("trackGuid", s.trackGuid());
                    item.put("attributeGuid", s.attributeGuid());
                    item.put("appliedOffsetFrames", s.appliedOffsetFrames());
                    item.put("movedKeyframes", s.movedKeyframes());
                    item.put("boundaryKeyframesInserted", s.boundaryKeyframesInserted());
                    item.put("beforeContinuity", encodeContinuity(s.beforeContinuity()));
                    item.put("afterContinuity", encodeContinuity(s.afterContinuity()));
                    summaries.add(item);
                }
                out.put("attributeSummaries", summaries);
                out.put("issues", List.of());
                return McpWriteResults.envelope(out);
            } catch (AnimationTimelineEditException preflight) {
                return preflightError(preflight.issues());
            }
        });
    }

    private static AnimationCyclicPhaseOffsetRequest parseRequest(final Map<String, Object> args) {
        final int loopStartFrame = requireInt(args.get("loopStartFrame"), "loopStartFrame");
        final int loopEndFrame = requireInt(args.get("loopEndFrame"), "loopEndFrame");
        final int basePhaseOffsetFrames = requireInt(args.get("basePhaseOffsetFrames"), "basePhaseOffsetFrames");
        final int cascadeStepFrames = args.get("cascadeStepFrames") == null
                ? 0
                : requireInt(args.get("cascadeStepFrames"), "cascadeStepFrames");
        final Object rawAttrs = args.get("attributeGuids");
        if (!(rawAttrs instanceof List<?> list) || list.isEmpty()) {
            throw new IllegalArgumentException("attributeGuids must be a non-empty array");
        }
        if (list.size() > AnimationCyclicPhaseOffsetPlanRequest.MAX_TARGET_ATTRIBUTES) {
            throw new IllegalArgumentException(
                    "attributeGuids exceeds maximum of " + AnimationCyclicPhaseOffsetPlanRequest.MAX_TARGET_ATTRIBUTES);
        }
        final List<String> attributeGuids = new ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) {
            attributeGuids.add(requireText(list.get(i), "attributeGuids[" + i + "]"));
        }
        final AnimationLoopUnclosedPolicy policy = args.get("unclosedLoopPolicy") == null
                ? AnimationLoopUnclosedPolicy.FAIL
                : parseUnclosedPolicy(args.get("unclosedLoopPolicy"));
        final AnimationCurveTools.LoopAnchor anchor = args.get("autoCloseAnchor") == null
                ? AnimationCurveTools.LoopAnchor.MATCH_START
                : parseLoopAnchor(args.get("autoCloseAnchor"));
        return new AnimationCyclicPhaseOffsetRequest(
                loopStartFrame, loopEndFrame, attributeGuids, basePhaseOffsetFrames, cascadeStepFrames, policy, anchor);
    }

    private static Map<String, Object> encodePlan(final AnimationCyclicPhaseOffsetPlan plan) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("dryRun", true);
        out.put("operationId", null);
        out.put("action", "cyclicPhaseOffset");
        out.put("valid", plan.isValid());
        out.put("loopStartFrame", plan.loopStartFrame());
        out.put("loopEndFrame", plan.loopEndFrame());
        out.put("basePhaseOffsetFrames", plan.basePhaseOffsetFrames());
        out.put("cascadeStepFrames", plan.cascadeStepFrames());
        out.put("affectedCount", plan.totalMovedKeyframes() + plan.totalBoundaryKeyframesInserted());
        out.put("affectedAttributes", plan.attributePlans().size());
        out.put("movedKeyframes", plan.totalMovedKeyframes());
        out.put("boundaryKeyframesInserted", plan.totalBoundaryKeyframesInserted());

        final List<Map<String, Object>> summaries = new ArrayList<>();
        for (final AnimationCyclicPhaseOffsetPlan.PhaseOffsetAttributePlan ap : plan.attributePlans()) {
            final Map<String, Object> item = new LinkedHashMap<>();
            item.put("trackGuid", ap.trackGuid());
            item.put("attributeGuid", ap.attributeGuid());
            item.put("kind", ap.kind().name());
            item.put("appliedOffsetFrames", ap.appliedOffsetFrames());
            item.put("movedKeyframes", ap.movedKeyframes());
            item.put("boundaryKeyframesInserted", ap.boundaryKeyframesInserted());
            item.put("framesToRemove", ap.framesToRemove());
            item.put("resultingKeyframes", encodeKeyframes(ap.resultingKeyframes()));
            item.put("beforeContinuity", encodeContinuity(ap.beforeContinuity()));
            item.put("afterContinuity", encodeContinuity(ap.afterContinuity()));
            summaries.add(item);
        }
        out.put("attributeSummaries", summaries);
        out.put("issues", encodeIssues(plan.issues()));
        return out;
    }

    private static Map<String, Object> encodeContinuity(
            final Optional<AnimationCurveTools.LoopSeamContinuity> continuityOpt) {
        if (continuityOpt.isEmpty()) {
            return null;
        }
        final AnimationCurveTools.LoopSeamContinuity c = continuityOpt.get();
        final Map<String, Object> m = new LinkedHashMap<>();
        m.put("startValue", c.startValue());
        m.put("endValue", c.endValue());
        m.put("valueDiscontinuity", c.valueDiscontinuity());
        m.put("startOutSlope", c.startOutSlope().isPresent() ? c.startOutSlope().getAsDouble() : null);
        m.put("endInSlope", c.endInSlope().isPresent() ? c.endInSlope().getAsDouble() : null);
        m.put(
                "tangentDiscontinuity",
                c.tangentDiscontinuity().isPresent() ? c.tangentDiscontinuity().getAsDouble() : null);
        m.put("valueContinuous", c.valueContinuous());
        m.put("tangentContinuous", c.tangentContinuous());
        return m;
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

    private static Map<String, Object> oneOfSuccessOrPreflightError(final Map<String, Object> success) {
        final Map<String, Object> errProps = new LinkedHashMap<>();
        errProps.put("ok", Map.of("const", false));
        errProps.put("error", text(128));
        errProps.put("issues", Map.of("type", "array", "items", issueSchema()));
        return Map.of("type", "object", "oneOf", List.of(success, object(errProps, List.of("ok", "error"))));
    }

    private static AnimationLoopUnclosedPolicy parseUnclosedPolicy(final Object raw) {
        final String text = requireText(raw, "unclosedLoopPolicy").toUpperCase(Locale.ROOT);
        try {
            return AnimationLoopUnclosedPolicy.valueOf(text);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Unsupported unclosedLoopPolicy: " + raw, ex);
        }
    }

    private static AnimationCurveTools.LoopAnchor parseLoopAnchor(final Object raw) {
        final String text = requireText(raw, "autoCloseAnchor").toUpperCase(Locale.ROOT);
        try {
            return AnimationCurveTools.LoopAnchor.valueOf(text);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Unsupported autoCloseAnchor: " + raw, ex);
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
