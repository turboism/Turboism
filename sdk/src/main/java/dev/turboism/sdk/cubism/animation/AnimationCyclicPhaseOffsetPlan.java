package dev.turboism.sdk.cubism.animation;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationCurveTools;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditIssue;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Deterministic, side-effect-free cyclic phase offset plan produced by
 * {@link AnimationCurveTools#planCyclicPhaseOffset(AnimationCyclicPhaseOffsetPlanRequest)}.
 *
 * @param loopStartFrame inclusive loop start frame
 * @param loopEndFrame inclusive loop end frame
 * @param basePhaseOffsetFrames signed base phase offset in frames
 * @param cascadeStepFrames signed per-attribute cascade step in frames
 * @param attributePlans ordered per-attribute mutation plans
 * @param issues preflight validation diagnostics; non-empty means the plan must not be applied
 */
@CubismEditor
public record AnimationCyclicPhaseOffsetPlan(
        int loopStartFrame,
        int loopEndFrame,
        int basePhaseOffsetFrames,
        int cascadeStepFrames,
        List<PhaseOffsetAttributePlan> attributePlans,
        List<AnimationTimelineEditIssue> issues) {

    /**
     * Validates plan fields and defensively copies lists.
     *
     * @param loopStartFrame loop start frame
     * @param loopEndFrame loop end frame
     * @param basePhaseOffsetFrames base offset in frames
     * @param cascadeStepFrames cascade step in frames
     * @param attributePlans non-null attribute plans
     * @param issues non-null preflight issues
     */
    public AnimationCyclicPhaseOffsetPlan {
        Objects.requireNonNull(attributePlans, "attributePlans");
        Objects.requireNonNull(issues, "issues");
        attributePlans = List.copyOf(attributePlans);
        issues = List.copyOf(issues);
    }

    /**
     * Computes a deterministic, side-effect-free cyclic loop phase-wrapping offset plan for the given request.
     *
     * @param request non-null cyclic phase offset planning snapshot
     * @return deterministic plan with per-attribute mutations, continuity reports, and any issues
     * @throws NullPointerException when {@code request} is {@code null}
     */
    public static AnimationCyclicPhaseOffsetPlan compute(final AnimationCyclicPhaseOffsetPlanRequest request) {
        return AnimationCyclicPhaseOffsetPlanner.plan(request);
    }

    /**
     * Returns {@code true} when preflight validation succeeded with zero issues.
     *
     * @return {@code true} if valid and safe to commit
     */
    public boolean isValid() {
        return issues.isEmpty();
    }

    /**
     * Total count of moved keyframes across all planned attributes.
     *
     * @return non-negative moved keyframe count
     */
    public int totalMovedKeyframes() {
        int sum = 0;
        for (final PhaseOffsetAttributePlan plan : attributePlans) {
            sum += plan.movedKeyframes();
        }
        return sum;
    }

    /**
     * Total count of newly synthesized boundary keyframes inserted across all planned attributes.
     *
     * @return non-negative boundary keyframe insertion count
     */
    public int totalBoundaryKeyframesInserted() {
        int sum = 0;
        for (final PhaseOffsetAttributePlan plan : attributePlans) {
            sum += plan.boundaryKeyframesInserted();
        }
        return sum;
    }

    /**
     * Planned mutation for one attribute including before/after loop seam continuity reports.
     *
     * @param trackGuid owning track GUID
     * @param attributeGuid target attribute GUID
     * @param kind attribute value kind
     * @param appliedOffsetFrames signed phase offset applied to this attribute (including cascade)
     * @param movedKeyframes number of original loop keyframes shifted to new frames
     * @param boundaryKeyframesInserted number of boundary keyframes synthesized at {@code loopStartFrame}/{@code loopEndFrame}
     * @param framesToRemove original frames inside the loop interval that no longer carry a keyframe
     * @param resultingKeyframes full sorted list of resulting keyframes on the attribute (including untouched keys outside the loop)
     * @param beforeContinuity loop seam continuity assessment prior to the phase offset, when evaluable
     * @param afterContinuity loop seam continuity assessment after the phase offset, when evaluable
     */
    @CubismEditor
    public record PhaseOffsetAttributePlan(
            String trackGuid,
            String attributeGuid,
            AnimationAttributeKind kind,
            int appliedOffsetFrames,
            int movedKeyframes,
            int boundaryKeyframesInserted,
            List<Integer> framesToRemove,
            List<AnimationKeyframe> resultingKeyframes,
            Optional<AnimationCurveTools.LoopSeamContinuity> beforeContinuity,
            Optional<AnimationCurveTools.LoopSeamContinuity> afterContinuity) {

        /**
         * Validates attribute plan fields.
         *
         * @param trackGuid non-blank track GUID
         * @param attributeGuid non-blank attribute GUID
         * @param kind non-null attribute kind
         * @param appliedOffsetFrames applied signed offset
         * @param movedKeyframes non-negative moved keyframe count
         * @param boundaryKeyframesInserted non-negative boundary insertion count
         * @param framesToRemove non-null list of frames to remove
         * @param resultingKeyframes non-null list of resulting keyframes
         * @param beforeContinuity non-null optional pre-offset continuity
         * @param afterContinuity non-null optional post-offset continuity
         */
        public PhaseOffsetAttributePlan {
            if (trackGuid == null || trackGuid.isBlank()) {
                throw new IllegalArgumentException("trackGuid must be non-blank");
            }
            if (attributeGuid == null || attributeGuid.isBlank()) {
                throw new IllegalArgumentException("attributeGuid must be non-blank");
            }
            Objects.requireNonNull(kind, "kind");
            if (movedKeyframes < 0) {
                throw new IllegalArgumentException("movedKeyframes must be >= 0");
            }
            if (boundaryKeyframesInserted < 0) {
                throw new IllegalArgumentException("boundaryKeyframesInserted must be >= 0");
            }
            Objects.requireNonNull(framesToRemove, "framesToRemove");
            Objects.requireNonNull(resultingKeyframes, "resultingKeyframes");
            Objects.requireNonNull(beforeContinuity, "beforeContinuity");
            Objects.requireNonNull(afterContinuity, "afterContinuity");
            framesToRemove = List.copyOf(framesToRemove);
            resultingKeyframes = List.copyOf(resultingKeyframes);
        }
    }
}
