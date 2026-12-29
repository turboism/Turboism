package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * Deterministic result of
 * {@link AnimationCurveTools#planSelectionRetime(AnimationSelectionRetimePlanRequest)}.
 *
 * @param anchorFrame fixed anchor frame around which selected items were scaled
 * @param scaleFactor applied scale factor
 * @param fixedEnd fixed anchor endpoint
 * @param attributePlans per-attribute keyframe replacement plans
 * @param markerMoves retimed scene marker moves
 * @param userDataEventMoves retimed track user-data event moves
 * @param issues preflight validation issues (empty when valid)
 */
@CubismEditor
public record AnimationSelectionRetimePlan(
        int anchorFrame,
        double scaleFactor,
        AnimationRetimeAnchor fixedEnd,
        List<AttributePlan> attributePlans,
        List<EventMove> markerMoves,
        List<TrackEventMove> userDataEventMoves,
        List<AnimationTimelineEditIssue> issues) {

    /**
     * Planned keyframe update for one attribute.
     *
     * @param trackGuid owning track GUID
     * @param attributeGuid attribute GUID
     * @param kind attribute value kind
     * @param framesToRemove source frames to remove before inserting remapped keyframes
     * @param resultingKeyframes full ordered list of resulting keyframes on the attribute
     * @param movedKeyframes count of selected keyframes processed on this attribute
     */
    @CubismEditor
    public record AttributePlan(
            String trackGuid,
            String attributeGuid,
            AnimationAttributeKind kind,
            List<Integer> framesToRemove,
            List<AnimationKeyframe> resultingKeyframes,
            int movedKeyframes) {

        /**
         * Validates and copies attribute plan fields.
         *
         * @param trackGuid owning track GUID
         * @param attributeGuid attribute GUID
         * @param kind attribute value kind
         * @param framesToRemove source frames to remove before inserting remapped keyframes
         * @param resultingKeyframes full ordered list of resulting keyframes on the attribute
         * @param movedKeyframes count of selected keyframes processed on this attribute
         */
        public AttributePlan {
            if (trackGuid == null || trackGuid.isBlank()) {
                throw new IllegalArgumentException("trackGuid must be non-blank");
            }
            if (attributeGuid == null || attributeGuid.isBlank()) {
                throw new IllegalArgumentException("attributeGuid must be non-blank");
            }
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(framesToRemove, "framesToRemove");
            Objects.requireNonNull(resultingKeyframes, "resultingKeyframes");
            if (movedKeyframes < 0) {
                throw new IllegalArgumentException("movedKeyframes must be >= 0");
            }
            framesToRemove = List.copyOf(framesToRemove);
            resultingKeyframes = List.copyOf(resultingKeyframes);
        }
    }

    /**
     * Planned move of one scene marker.
     *
     * @param sourceFrame original marker frame
     * @param targetFrame retimed marker frame
     * @param label marker label
     */
    @CubismEditor
    public record EventMove(int sourceFrame, int targetFrame, String label) {

        /**
         * Validates event move fields.
         *
         * @param sourceFrame original marker frame
         * @param targetFrame retimed marker frame
         * @param label marker label
         */
        public EventMove {
            Objects.requireNonNull(label, "label");
        }
    }

    /**
     * Planned move of one track user-data event.
     *
     * @param trackGuid owning track GUID
     * @param sourceFrame original event frame
     * @param targetFrame retimed event frame
     * @param value user-data payload text
     */
    @CubismEditor
    public record TrackEventMove(String trackGuid, int sourceFrame, int targetFrame, String value) {

        /**
         * Validates track event move fields.
         *
         * @param trackGuid owning track GUID
         * @param sourceFrame original event frame
         * @param targetFrame retimed event frame
         * @param value user-data payload text
         */
        public TrackEventMove {
            if (trackGuid == null || trackGuid.isBlank()) {
                throw new IllegalArgumentException("trackGuid must be non-blank");
            }
            Objects.requireNonNull(value, "value");
        }
    }

    /**
     * Validates and copies plan fields.
     *
     * @param anchorFrame fixed anchor frame around which selected items were scaled
     * @param scaleFactor applied scale factor
     * @param fixedEnd fixed anchor endpoint
     * @param attributePlans per-attribute keyframe replacement plans
     * @param markerMoves retimed scene marker moves
     * @param userDataEventMoves retimed track user-data event moves
     * @param issues preflight validation issues (empty when valid)
     */
    public AnimationSelectionRetimePlan {
        if (!Double.isFinite(scaleFactor) || scaleFactor <= 0.0) {
            throw new IllegalArgumentException("scaleFactor must be positive and finite");
        }
        Objects.requireNonNull(fixedEnd, "fixedEnd");
        Objects.requireNonNull(attributePlans, "attributePlans");
        Objects.requireNonNull(markerMoves, "markerMoves");
        Objects.requireNonNull(userDataEventMoves, "userDataEventMoves");
        Objects.requireNonNull(issues, "issues");
        attributePlans = List.copyOf(attributePlans);
        markerMoves = List.copyOf(markerMoves);
        userDataEventMoves = List.copyOf(userDataEventMoves);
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
     * Total number of selected keyframes across all attributes in this plan.
     *
     * @return total moved keyframe count
     */
    public int totalMovedKeyframes() {
        int total = 0;
        for (final AttributePlan plan : attributePlans) {
            total += plan.movedKeyframes();
        }
        return total;
    }

    /**
     * Total number of retimed timeline events (scene markers plus track user-data events).
     *
     * @return total moved event count
     */
    public int totalMovedEvents() {
        return markerMoves.size() + userDataEventMoves.size();
    }
}
