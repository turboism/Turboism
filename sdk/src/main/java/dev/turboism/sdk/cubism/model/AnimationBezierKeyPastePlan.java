package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Deterministic result of
 * {@link AnimationCurveTools#planBezierKeyPaste(AnimationBezierKeyPastePlanRequest)}.
 *
 * @param offsetFrame applied frame offset
 * @param attributePlans per-attribute paste plans
 * @param unmatchedParameters parameters skipped under {@link AnimationPasteMissingParameterPolicy#SKIP_UNDEFINED_PARAMETER}
 * @param issues preflight validation issues (empty when valid)
 */
@CubismEditor
public record AnimationBezierKeyPastePlan(
        int offsetFrame,
        List<AttributePastePlan> attributePlans,
        List<UnmatchedParameter> unmatchedParameters,
        List<AnimationTimelineEditIssue> issues) {

    /**
     * Planned update to an adjacent pre-existing keyframe's outgoing segment leading into a pasted keyframe.
     *
     * @param frame frame of the adjacent existing keyframe
     * @param curveType optional outgoing curve type to set on that keyframe
     * @param outHandle optional outgoing Bezier handle to set on that keyframe
     */
    @CubismEditor
    public record AdjacentHandleUpdate(
            int frame, Optional<AnimationCurveType> curveType, Optional<AnimationBezierHandle> outHandle) {

        /**
         * Validates adjacent handle update fields.
         *
         * @param frame frame of the adjacent existing keyframe
         * @param curveType optional outgoing curve type to set on that keyframe
         * @param outHandle optional outgoing Bezier handle to set on that keyframe
         */
        public AdjacentHandleUpdate {
            Objects.requireNonNull(curveType, "curveType");
            Objects.requireNonNull(outHandle, "outHandle");
        }
    }

    /**
     * Planned paste mutations for one target attribute.
     *
     * @param trackGuid owning track GUID
     * @param attributeGuid existing attribute GUID, or empty when creating a new {@code live2dParam_} attribute
     * @param parameterId bound Live2D parameter ID, when applicable
     * @param kind attribute value kind
     * @param requiresAttributeCreation whether a missing {@code live2dParam_} attribute must be created on the track
     * @param requiresAttributeActivation whether an inactive existing attribute must be activated
     * @param framesToRemove existing frames to delete prior to writing (when {@code replaceExistingInRange} is enabled)
     * @param keyframesToWrite ordered keyframes to write onto the attribute
     * @param adjacentHandleUpdates outgoing curve/handle updates on pre-existing predecessor keyframes
     */
    @CubismEditor
    public record AttributePastePlan(
            String trackGuid,
            Optional<String> attributeGuid,
            Optional<ParameterId> parameterId,
            AnimationAttributeKind kind,
            boolean requiresAttributeCreation,
            boolean requiresAttributeActivation,
            List<Integer> framesToRemove,
            List<AnimationKeyframe> keyframesToWrite,
            List<AdjacentHandleUpdate> adjacentHandleUpdates) {

        /**
         * Validates and copies attribute paste plan fields.
         *
         * @param trackGuid owning track GUID
         * @param attributeGuid existing attribute GUID, or empty when creating a new {@code live2dParam_} attribute
         * @param parameterId bound Live2D parameter ID, when applicable
         * @param kind attribute value kind
         * @param requiresAttributeCreation whether a missing {@code live2dParam_} attribute must be created on the track
         * @param requiresAttributeActivation whether an inactive existing attribute must be activated
         * @param framesToRemove existing frames to delete prior to writing
         * @param keyframesToWrite ordered keyframes to write onto the attribute
         * @param adjacentHandleUpdates outgoing curve/handle updates on pre-existing predecessor keyframes
         */
        public AttributePastePlan {
            if (trackGuid == null || trackGuid.isBlank()) {
                throw new IllegalArgumentException("trackGuid must be non-blank");
            }
            Objects.requireNonNull(attributeGuid, "attributeGuid");
            Objects.requireNonNull(parameterId, "parameterId");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(framesToRemove, "framesToRemove");
            Objects.requireNonNull(keyframesToWrite, "keyframesToWrite");
            Objects.requireNonNull(adjacentHandleUpdates, "adjacentHandleUpdates");
            framesToRemove = List.copyOf(framesToRemove);
            keyframesToWrite = List.copyOf(keyframesToWrite);
            adjacentHandleUpdates = List.copyOf(adjacentHandleUpdates);
        }
    }

    /**
     * Record of a parameter entry skipped because the target model does not define that parameter.
     *
     * @param trackGuid target track GUID
     * @param parameterId undefined parameter ID
     * @param reason structured human-readable reason
     */
    @CubismEditor
    public record UnmatchedParameter(String trackGuid, ParameterId parameterId, String reason) {

        /**
         * Validates unmatched parameter fields.
         *
         * @param trackGuid target track GUID
         * @param parameterId undefined parameter ID
         * @param reason structured human-readable reason
         */
        public UnmatchedParameter {
            if (trackGuid == null || trackGuid.isBlank()) {
                throw new IllegalArgumentException("trackGuid must be non-blank");
            }
            Objects.requireNonNull(parameterId, "parameterId");
            if (reason == null || reason.isBlank()) {
                throw new IllegalArgumentException("reason must be non-blank");
            }
        }
    }

    /**
     * Validates and copies plan fields.
     *
     * @param offsetFrame applied frame offset
     * @param attributePlans per-attribute paste plans
     * @param unmatchedParameters parameters skipped under {@link AnimationPasteMissingParameterPolicy#SKIP_UNDEFINED_PARAMETER}
     * @param issues preflight validation issues (empty when valid)
     */
    public AnimationBezierKeyPastePlan {
        Objects.requireNonNull(attributePlans, "attributePlans");
        Objects.requireNonNull(unmatchedParameters, "unmatchedParameters");
        Objects.requireNonNull(issues, "issues");
        attributePlans = List.copyOf(attributePlans);
        unmatchedParameters = List.copyOf(unmatchedParameters);
        issues = List.copyOf(issues);
    }

    /**
     * Returns {@code true} when preflight validation produced no issues.
     *
     * @return whether this plan is valid and safe to commit
     */
    public boolean isValid() {
        return issues.isEmpty();
    }

    /**
     * Total count of keyframes to be written across all attributes.
     *
     * @return total written keyframe count
     */
    public int totalWrittenKeyframes() {
        int total = 0;
        for (final AttributePastePlan plan : attributePlans) {
            total += plan.keyframesToWrite().size();
        }
        return total;
    }

    /**
     * Count of missing {@code live2dParam_} attributes that will be auto-created.
     *
     * @return created attribute count
     */
    public int createdAttributes() {
        int count = 0;
        for (final AttributePastePlan plan : attributePlans) {
            if (plan.requiresAttributeCreation()) {
                count++;
            }
        }
        return count;
    }

    /**
     * Count of existing inactive attributes that will be activated.
     *
     * @return activated attribute count
     */
    public int activatedAttributes() {
        int count = 0;
        for (final AttributePastePlan plan : attributePlans) {
            if (plan.requiresAttributeActivation()) {
                count++;
            }
        }
        return count;
    }
}
