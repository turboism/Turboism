package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * Structured preflight validation issue produced by deterministic timeline planning
 * ({@link AnimationCurveTools#planSelectionRetime(AnimationSelectionRetimePlanRequest)} and
 * {@link AnimationCurveTools#planBezierKeyPaste(AnimationBezierKeyPastePlanRequest)}) and attached
 * to {@link AnimationTimelineEditException} when a scene-level write is rejected before opening a
 * native undo transaction.
 *
 * @param code machine-readable diagnostic code
 * @param trackGuid optional track GUID involved in the issue
 * @param attributeGuid optional attribute GUID involved in the issue
 * @param sourceFrame optional source frame index involved in the issue
 * @param targetFrame optional target frame index involved in the issue
 * @param message human-readable explanation of the conflict or constraint violation
 */
@CubismEditor
public record AnimationTimelineEditIssue(
        EditIssueCode code,
        Optional<String> trackGuid,
        Optional<String> attributeGuid,
        OptionalInt sourceFrame,
        OptionalInt targetFrame,
        String message) {

    /** Categorized preflight diagnostic code. */
    @CubismEditor
    public enum EditIssueCode {
        /** Target frame falls outside the scene duration bounds. */
        OUT_OF_SCENE_BOUNDS,
        /** Target frame falls outside the owning track bounds. */
        OUT_OF_TRACK_BOUNDS,
        /** Target track is locked ({@code editable() == false}). */
        TRACK_LOCKED,
        /** Target attribute is locked ({@code editable() == false}). */
        ATTRIBUTE_LOCKED,
        /** Scene markers are locked ({@code lockMarker() == true}). */
        MARKER_LOCKED,
        /** Two keyframes collide on a target frame or invert chronological order. */
        KEYFRAME_COLLISION,
        /** Two timeline events (scene markers or user-data events) collide on a target frame. */
        EVENT_COLLISION,
        /** A Bezier control handle falls outside its interval's {@code [startFrame, endFrame]} time span. */
        NON_MONOTONIC_BEZIER_HANDLE,
        /** Scalar value falls outside the target parameter or attribute {@code [rangeMin, rangeMax]} bounds. */
        VALUE_OUT_OF_RANGE,
        /** Referenced keyframe does not exist on the attribute. */
        MISSING_KEYFRAME,
        /** Referenced scene marker or track user-data event does not exist. */
        MISSING_EVENT,
        /** Target attribute could not be found in the scene. */
        ATTRIBUTE_NOT_FOUND,
        /** Target track could not be found in the scene. */
        TRACK_NOT_FOUND,
        /** Referenced Live2D parameter is not defined on the target model. */
        PARAMETER_NOT_DEFINED,
        /** Attribute kind is unsupported for the requested operation or value payload. */
        UNSUPPORTED_ATTRIBUTE_KIND,
        /** Operation exceeds {@link AnimationScene#MAX_KEYFRAME_BATCH_OPERATIONS}. */
        BUDGET_EXCEEDED,
        /** Requested loop interval {@code [loopStartFrame, loopEndFrame]} is invalid ({@code loopStartFrame >= loopEndFrame}). */
        INVALID_LOOP_RANGE,
        /** Target attribute's evaluated start and end values across the loop seam are not closed within tolerance. */
        LOOP_NOT_CLOSED,
        /** Target attribute has no keyframes within the requested loop interval. */
        EMPTY_LOOP_RANGE
    }

    /**
     * Validates non-null fields.
     *
     * @param code diagnostic code
     * @param trackGuid optional track GUID
     * @param attributeGuid optional attribute GUID
     * @param sourceFrame optional source frame
     * @param targetFrame optional target frame
     * @param message non-blank human-readable message
     */
    public AnimationTimelineEditIssue {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(trackGuid, "trackGuid");
        Objects.requireNonNull(attributeGuid, "attributeGuid");
        Objects.requireNonNull(sourceFrame, "sourceFrame");
        Objects.requireNonNull(targetFrame, "targetFrame");
        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException("message must be non-blank");
        }
    }
}
