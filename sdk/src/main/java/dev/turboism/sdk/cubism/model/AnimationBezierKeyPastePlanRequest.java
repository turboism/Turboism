package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * Pure, EDT-independent input snapshot for
 * {@link AnimationCurveTools#planBezierKeyPaste(AnimationBezierKeyPastePlanRequest)}.
 *
 * @param sceneStartFrame inclusive scene start frame
 * @param sceneDurationFrames positive scene duration in frames
 * @param bezierRestricted whether the scene enforces restricted thirds Bezier handles
 * @param offsetFrame signed frame offset added to every entry's {@code sourceFrame}
 * @param replaceExistingInRange when {@code true}, clears existing keys inside each attribute's pasted {@code [minTargetFrame, maxTargetFrame]} span before inserting
 * @param missingParameterPolicy policy for missing or inactive {@code live2dParam_} attributes
 * @param targets target attribute descriptors resolved against the destination tracks
 * @param entries keyframe entries to paste
 */
@CubismEditor
public record AnimationBezierKeyPastePlanRequest(
        int sceneStartFrame,
        int sceneDurationFrames,
        boolean bezierRestricted,
        int offsetFrame,
        boolean replaceExistingInRange,
        AnimationPasteMissingParameterPolicy missingParameterPolicy,
        List<TargetAttribute> targets,
        List<AnimationPasteKeyEntry> entries) {

    /** Maximum number of keyframe entries permitted in a single Bezier paste plan. */
    public static final int MAX_ENTRIES = AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS;

    /**
     * Pure snapshot of one destination attribute (existing or auto-creatable from a model parameter).
     *
     * @param trackGuid target track GUID
     * @param attributeGuid existing attribute GUID, if present
     * @param parameterId bound Live2D parameter ID, if applicable
     * @param kind attribute value kind
     * @param trackStartFrame inclusive track start frame
     * @param trackDurationFrames positive track duration in frames
     * @param trackEditable whether the target track is unlocked
     * @param attributeEditable whether the target attribute is unlocked (true when creating a new attribute)
     * @param attributeActive whether the target attribute is currently active
     * @param attributeExists whether the attribute already exists on the track
     * @param parameterDefinedInModel whether {@code parameterId} exists on the track's Live2D model
     * @param rangeMin optional inclusive minimum allowed scalar value
     * @param rangeMax optional inclusive maximum allowed scalar value
     * @param existingKeyframes existing keyframes currently on the attribute
     */
    @CubismEditor
    public record TargetAttribute(
            String trackGuid,
            Optional<String> attributeGuid,
            Optional<ParameterId> parameterId,
            AnimationAttributeKind kind,
            int trackStartFrame,
            int trackDurationFrames,
            boolean trackEditable,
            boolean attributeEditable,
            boolean attributeActive,
            boolean attributeExists,
            boolean parameterDefinedInModel,
            OptionalDouble rangeMin,
            OptionalDouble rangeMax,
            List<AnimationKeyframe> existingKeyframes) {

        /**
         * Validates and copies target attribute fields.
         *
         * @param trackGuid target track GUID
         * @param attributeGuid existing attribute GUID, if present
         * @param parameterId bound Live2D parameter ID, if applicable
         * @param kind attribute value kind
         * @param trackStartFrame inclusive track start frame
         * @param trackDurationFrames positive track duration in frames
         * @param trackEditable whether the target track is unlocked
         * @param attributeEditable whether the target attribute is unlocked
         * @param attributeActive whether the target attribute is currently active
         * @param attributeExists whether the attribute already exists on the track
         * @param parameterDefinedInModel whether {@code parameterId} exists on the track's Live2D model
         * @param rangeMin optional inclusive minimum allowed scalar value
         * @param rangeMax optional inclusive maximum allowed scalar value
         * @param existingKeyframes existing keyframes currently on the attribute
         */
        public TargetAttribute {
            if (trackGuid == null || trackGuid.isBlank()) {
                throw new IllegalArgumentException("trackGuid must be non-blank");
            }
            Objects.requireNonNull(attributeGuid, "attributeGuid");
            Objects.requireNonNull(parameterId, "parameterId");
            Objects.requireNonNull(kind, "kind");
            if (trackDurationFrames <= 0) {
                throw new IllegalArgumentException("trackDurationFrames must be > 0");
            }
            Objects.requireNonNull(rangeMin, "rangeMin");
            Objects.requireNonNull(rangeMax, "rangeMax");
            Objects.requireNonNull(existingKeyframes, "existingKeyframes");
            existingKeyframes = List.copyOf(existingKeyframes);
        }
    }

    /**
     * Validates and copies plan request fields.
     *
     * @param sceneStartFrame inclusive scene start frame
     * @param sceneDurationFrames positive scene duration in frames
     * @param bezierRestricted whether the scene enforces restricted thirds Bezier handles
     * @param offsetFrame signed frame offset added to every entry's {@code sourceFrame}
     * @param replaceExistingInRange when {@code true}, clears existing keys inside each attribute's pasted span before inserting
     * @param missingParameterPolicy policy for missing or inactive {@code live2dParam_} attributes
     * @param targets target attribute descriptors resolved against the destination tracks
     * @param entries keyframe entries to paste
     */
    public AnimationBezierKeyPastePlanRequest {
        if (sceneDurationFrames <= 0) {
            throw new IllegalArgumentException("sceneDurationFrames must be > 0");
        }
        Objects.requireNonNull(missingParameterPolicy, "missingParameterPolicy");
        Objects.requireNonNull(targets, "targets");
        Objects.requireNonNull(entries, "entries");
        targets = List.copyOf(targets);
        entries = List.copyOf(entries);
    }
}
