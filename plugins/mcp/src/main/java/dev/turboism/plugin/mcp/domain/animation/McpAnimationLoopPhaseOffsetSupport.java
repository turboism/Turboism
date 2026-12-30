package dev.turboism.plugin.mcp.domain.animation;

import static dev.turboism.plugin.mcp.domain.animation.McpAnimationSchemaHelpers.*;
import static dev.turboism.plugin.mcp.domain.animation.McpAnimationValueCodec.*;
import static dev.turboism.plugin.mcp.support.McpSchemas.*;

import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetPlan;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetPlanRequest;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetRequest;
import dev.turboism.sdk.cubism.animation.AnimationCyclicPhaseOffsetResult;
import dev.turboism.sdk.cubism.animation.AnimationLoopUnclosedPolicy;
import dev.turboism.sdk.cubism.model.AnimationCurveTools;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Schema, request parser, and dry-run/write handler for
 * {@link McpAnimationDomain#LOOP_PHASE_OFFSET}.
 */
final class McpAnimationLoopPhaseOffsetSupport {

    private static final List<String> UNCLOSED_POLICIES = List.of("FAIL", "AUTO_CLOSE");
    private static final List<String> LOOP_ANCHORS = List.of("MATCH_START", "MATCH_END", "AVERAGE");

    private McpAnimationLoopPhaseOffsetSupport() {}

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
        return domain.executeTimelineEdit(
                McpAnimationDomain.LOOP_PHASE_OFFSET,
                args,
                McpAnimationLoopPhaseOffsetSupport::parseRequest,
                (scene, request) -> encodePlan(scene.planCyclicPhaseOffset(request)),
                (scene, request) -> encodeResult(
                        scene.applyCyclicPhaseOffset(request), requireText(args.get("operationId"), "operationId")));
    }

    private static Map<String, Object> encodeResult(
            final AnimationCyclicPhaseOffsetResult result, final String operationId) {
        final Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("dryRun", false);
        out.put("operationId", operationId);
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
        return out;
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
                : parseEnum(args.get("unclosedLoopPolicy"), AnimationLoopUnclosedPolicy.class, "unclosedLoopPolicy");
        final AnimationCurveTools.LoopAnchor anchor = args.get("autoCloseAnchor") == null
                ? AnimationCurveTools.LoopAnchor.MATCH_START
                : parseEnum(args.get("autoCloseAnchor"), AnimationCurveTools.LoopAnchor.class, "autoCloseAnchor");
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
}
