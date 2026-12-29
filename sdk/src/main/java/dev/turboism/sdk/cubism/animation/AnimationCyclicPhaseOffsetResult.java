package dev.turboism.sdk.cubism.animation;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.AnimationCurveTools;
import dev.turboism.sdk.cubism.model.AnimationScene;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Summary returned by {@link AnimationScene#applyCyclicPhaseOffset(AnimationCyclicPhaseOffsetRequest)}.
 *
 * @param loopStartFrame inclusive loop start frame
 * @param loopEndFrame inclusive loop end frame
 * @param basePhaseOffsetFrames signed base phase offset in frames
 * @param cascadeStepFrames signed cascade step in frames
 * @param affectedAttributes number of attributes modified
 * @param movedKeyframes total number of original loop keyframes shifted to new frames
 * @param boundaryKeyframesInserted total number of boundary keyframes synthesized at loop boundaries
 * @param attributeSummaries ordered per-attribute summaries including before/after seam continuity
 */
@CubismEditor
public record AnimationCyclicPhaseOffsetResult(
        int loopStartFrame,
        int loopEndFrame,
        int basePhaseOffsetFrames,
        int cascadeStepFrames,
        int affectedAttributes,
        int movedKeyframes,
        int boundaryKeyframesInserted,
        List<AttributeSummary> attributeSummaries) {

    /**
     * Validates result fields and defensively copies summaries.
     *
     * @param loopStartFrame loop start frame
     * @param loopEndFrame loop end frame
     * @param basePhaseOffsetFrames base offset
     * @param cascadeStepFrames cascade step
     * @param affectedAttributes non-negative affected attribute count
     * @param movedKeyframes non-negative moved keyframe count
     * @param boundaryKeyframesInserted non-negative boundary insertion count
     * @param attributeSummaries non-null list of per-attribute summaries
     */
    public AnimationCyclicPhaseOffsetResult {
        if (affectedAttributes < 0 || movedKeyframes < 0 || boundaryKeyframesInserted < 0) {
            throw new IllegalArgumentException("result counts must be >= 0");
        }
        Objects.requireNonNull(attributeSummaries, "attributeSummaries");
        attributeSummaries = List.copyOf(attributeSummaries);
    }

    /**
     * Per-attribute summary of an applied cyclic phase offset.
     *
     * @param trackGuid owning track GUID
     * @param attributeGuid target attribute GUID
     * @param appliedOffsetFrames signed phase offset applied to this attribute
     * @param movedKeyframes number of moved keyframes on this attribute
     * @param boundaryKeyframesInserted number of boundary keyframes inserted on this attribute
     * @param beforeContinuity pre-offset loop seam continuity report
     * @param afterContinuity post-offset loop seam continuity report
     */
    @CubismEditor
    public record AttributeSummary(
            String trackGuid,
            String attributeGuid,
            int appliedOffsetFrames,
            int movedKeyframes,
            int boundaryKeyframesInserted,
            Optional<AnimationCurveTools.LoopSeamContinuity> beforeContinuity,
            Optional<AnimationCurveTools.LoopSeamContinuity> afterContinuity) {

        /**
         * Validates per-attribute summary fields.
         *
         * @param trackGuid non-blank track GUID
         * @param attributeGuid non-blank attribute GUID
         * @param appliedOffsetFrames applied offset
         * @param movedKeyframes non-negative moved keyframe count
         * @param boundaryKeyframesInserted non-negative boundary insertion count
         * @param beforeContinuity non-null optional pre-offset continuity
         * @param afterContinuity non-null optional post-offset continuity
         */
        public AttributeSummary {
            if (trackGuid == null || trackGuid.isBlank()) {
                throw new IllegalArgumentException("trackGuid must be non-blank");
            }
            if (attributeGuid == null || attributeGuid.isBlank()) {
                throw new IllegalArgumentException("attributeGuid must be non-blank");
            }
            if (movedKeyframes < 0 || boundaryKeyframesInserted < 0) {
                throw new IllegalArgumentException("counts must be >= 0");
            }
            Objects.requireNonNull(beforeContinuity, "beforeContinuity");
            Objects.requireNonNull(afterContinuity, "afterContinuity");
        }
    }
}
