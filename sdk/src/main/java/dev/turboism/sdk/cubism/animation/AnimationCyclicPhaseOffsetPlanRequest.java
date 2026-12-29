package dev.turboism.sdk.cubism.animation;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationCurveTools;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import java.util.List;
import java.util.Objects;

/**
 * Immutable planning snapshot consumed by
 * {@link AnimationCurveTools#planCyclicPhaseOffset(AnimationCyclicPhaseOffsetPlanRequest)}.
 *
 * <p>Target attributes are ordered; attribute at index {@code i} receives effective phase offset
 * {@code basePhaseOffsetFrames + i * cascadeStepFrames}.</p>
 *
 * @param sceneStartFrame scene start frame index
 * @param sceneDurationFrames scene duration in frames (positive)
 * @param loopStartFrame inclusive loop start frame index
 * @param loopEndFrame inclusive loop end frame index
 * @param basePhaseOffsetFrames signed base phase offset in frames applied to the first target
 * @param cascadeStepFrames signed per-target incremental offset in frames
 * @param unclosedLoopPolicy policy applied when a target attribute is not closed across the loop seam
 * @param autoCloseAnchor loop anchor used when {@code unclosedLoopPolicy == AnimationLoopUnclosedPolicy.AUTO_CLOSE}
 * @param targets ordered list of target attributes to offset
 */
@CubismEditor
public record AnimationCyclicPhaseOffsetPlanRequest(
        int sceneStartFrame,
        int sceneDurationFrames,
        int loopStartFrame,
        int loopEndFrame,
        int basePhaseOffsetFrames,
        int cascadeStepFrames,
        AnimationLoopUnclosedPolicy unclosedLoopPolicy,
        AnimationCurveTools.LoopAnchor autoCloseAnchor,
        List<PhaseOffsetTargetAttribute> targets) {

    /** Maximum number of target attributes accepted in a single cyclic phase-offset request. */
    public static final int MAX_TARGET_ATTRIBUTES = 512;

    /**
     * Validates plan request fields and defensively copies collections.
     *
     * @param sceneStartFrame scene start frame
     * @param sceneDurationFrames positive scene duration
     * @param loopStartFrame loop start frame
     * @param loopEndFrame loop end frame
     * @param basePhaseOffsetFrames signed base offset
     * @param cascadeStepFrames signed cascade increment
     * @param unclosedLoopPolicy non-null unclosed loop policy
     * @param autoCloseAnchor non-null loop anchor for auto-close
     * @param targets non-null ordered list of target attributes
     */
    public AnimationCyclicPhaseOffsetPlanRequest {
        if (sceneDurationFrames <= 0) {
            throw new IllegalArgumentException("sceneDurationFrames must be > 0");
        }
        Objects.requireNonNull(unclosedLoopPolicy, "unclosedLoopPolicy");
        Objects.requireNonNull(autoCloseAnchor, "autoCloseAnchor");
        Objects.requireNonNull(targets, "targets");
        targets = List.copyOf(targets);
    }

    /**
     * Snapshot of one target attribute and its owning track bounds/editability.
     *
     * @param trackGuid non-blank owning track GUID
     * @param trackStartFrame owning track start frame
     * @param trackDurationFrames owning track duration in frames (positive)
     * @param trackEditable whether the owning track is editable (not locked)
     * @param attributeGuid non-blank target attribute GUID
     * @param kind attribute value kind
     * @param attributeEditable whether the attribute is editable (not locked)
     * @param keyframes complete list of existing keyframes on the attribute
     */
    @CubismEditor
    public record PhaseOffsetTargetAttribute(
            String trackGuid,
            int trackStartFrame,
            int trackDurationFrames,
            boolean trackEditable,
            String attributeGuid,
            AnimationAttributeKind kind,
            boolean attributeEditable,
            List<AnimationKeyframe> keyframes) {

        /**
         * Validates target attribute snapshot fields.
         *
         * @param trackGuid non-blank track GUID
         * @param trackStartFrame track start frame
         * @param trackDurationFrames positive track duration
         * @param trackEditable track editability
         * @param attributeGuid non-blank attribute GUID
         * @param kind non-null attribute kind
         * @param attributeEditable attribute editability
         * @param keyframes non-null list of existing keyframes
         */
        public PhaseOffsetTargetAttribute {
            if (trackGuid == null || trackGuid.isBlank()) {
                throw new IllegalArgumentException("trackGuid must be non-blank");
            }
            if (trackDurationFrames <= 0) {
                throw new IllegalArgumentException("trackDurationFrames must be > 0");
            }
            if (attributeGuid == null || attributeGuid.isBlank()) {
                throw new IllegalArgumentException("attributeGuid must be non-blank");
            }
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(keyframes, "keyframes");
            keyframes = List.copyOf(keyframes);
        }
    }
}
