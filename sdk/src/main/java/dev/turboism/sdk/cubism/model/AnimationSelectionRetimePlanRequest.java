package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Pure, EDT-independent input snapshot for
 * {@link AnimationCurveTools#planSelectionRetime(AnimationSelectionRetimePlanRequest)}.
 *
 * @param sceneStartFrame inclusive scene start frame
 * @param sceneDurationFrames positive scene duration in frames
 * @param lockMarker whether scene markers are locked against editing
 * @param bezierRestricted whether Bezier control handles are restricted to interval thirds
 * @param sceneMarkers existing scene markers keyed by frame
 * @param selectedMarkerFrames selected scene marker frames to retime
 * @param tracks track snapshots participating in the retime selection
 * @param fixedEnd fixed anchor endpoint ({@link AnimationRetimeAnchor#EARLIEST} or {@link AnimationRetimeAnchor#LATEST})
 * @param scaleFactor positive finite time scale factor
 */
@CubismEditor
public record AnimationSelectionRetimePlanRequest(
        int sceneStartFrame,
        int sceneDurationFrames,
        boolean lockMarker,
        boolean bezierRestricted,
        Map<Integer, String> sceneMarkers,
        List<Integer> selectedMarkerFrames,
        List<TrackInput> tracks,
        AnimationRetimeAnchor fixedEnd,
        double scaleFactor) {

    /** Maximum total selected keyframes, markers, and user-data events permitted in a single retime plan. */
    public static final int MAX_SELECTED_ELEMENTS = AnimationScene.MAX_KEYFRAME_BATCH_OPERATIONS;

    /**
     * Per-attribute snapshot for selection retime planning.
     *
     * @param attributeGuid attribute GUID
     * @param kind attribute value kind
     * @param editable whether the attribute is unlocked for editing
     * @param keyframes existing keyframes on the attribute
     * @param selectedFrames explicit frames selected for retiming on this attribute
     * @param intervalPresetsByStartFrame optional easing presets keyed by source segment start frame
     */
    @CubismEditor
    public record AttributeInput(
            String attributeGuid,
            AnimationAttributeKind kind,
            boolean editable,
            List<AnimationKeyframe> keyframes,
            List<Integer> selectedFrames,
            Map<Integer, AnimationEasingPreset> intervalPresetsByStartFrame) {

        /**
         * Validates and copies attribute input fields.
         *
         * @param attributeGuid attribute GUID
         * @param kind attribute value kind
         * @param editable whether the attribute is unlocked for editing
         * @param keyframes existing keyframes on the attribute
         * @param selectedFrames explicit frames selected for retiming on this attribute
         * @param intervalPresetsByStartFrame optional easing presets keyed by source segment start frame
         */
        public AttributeInput {
            if (attributeGuid == null || attributeGuid.isBlank()) {
                throw new IllegalArgumentException("attributeGuid must be non-blank");
            }
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(keyframes, "keyframes");
            Objects.requireNonNull(selectedFrames, "selectedFrames");
            Objects.requireNonNull(intervalPresetsByStartFrame, "intervalPresetsByStartFrame");
            keyframes = List.copyOf(keyframes);
            selectedFrames = List.copyOf(selectedFrames);
            intervalPresetsByStartFrame = Map.copyOf(intervalPresetsByStartFrame);
        }
    }

    /**
     * Per-track snapshot for selection retime planning.
     *
     * @param trackGuid track GUID
     * @param startFrame inclusive track start frame
     * @param durationFrames positive track duration in frames
     * @param editable whether the track is unlocked for editing
     * @param attributes attributes on this track participating in the selection
     * @param userDataEvents existing user-data events keyed by frame
     * @param selectedUserDataEventFrames explicit user-data event frames selected for retiming
     */
    @CubismEditor
    public record TrackInput(
            String trackGuid,
            int startFrame,
            int durationFrames,
            boolean editable,
            List<AttributeInput> attributes,
            Map<Integer, String> userDataEvents,
            List<Integer> selectedUserDataEventFrames) {

        /**
         * Validates and copies track input fields.
         *
         * @param trackGuid track GUID
         * @param startFrame inclusive track start frame
         * @param durationFrames positive track duration in frames
         * @param editable whether the track is unlocked for editing
         * @param attributes attributes on this track participating in the selection
         * @param userDataEvents existing user-data events keyed by frame
         * @param selectedUserDataEventFrames explicit user-data event frames selected for retiming
         */
        public TrackInput {
            if (trackGuid == null || trackGuid.isBlank()) {
                throw new IllegalArgumentException("trackGuid must be non-blank");
            }
            if (durationFrames <= 0) {
                throw new IllegalArgumentException("durationFrames must be > 0");
            }
            Objects.requireNonNull(attributes, "attributes");
            Objects.requireNonNull(userDataEvents, "userDataEvents");
            Objects.requireNonNull(selectedUserDataEventFrames, "selectedUserDataEventFrames");
            attributes = List.copyOf(attributes);
            userDataEvents = Map.copyOf(userDataEvents);
            selectedUserDataEventFrames = List.copyOf(selectedUserDataEventFrames);
        }
    }

    /**
     * Validates and copies plan request fields.
     *
     * @param sceneStartFrame inclusive scene start frame
     * @param sceneDurationFrames positive scene duration in frames
     * @param lockMarker whether scene markers are locked against editing
     * @param bezierRestricted whether Bezier control handles are restricted to interval thirds
     * @param sceneMarkers existing scene markers keyed by frame
     * @param selectedMarkerFrames selected scene marker frames to retime
     * @param tracks track snapshots participating in the retime selection
     * @param fixedEnd fixed anchor endpoint
     * @param scaleFactor positive finite time scale factor
     */
    public AnimationSelectionRetimePlanRequest {
        if (sceneDurationFrames <= 0) {
            throw new IllegalArgumentException("sceneDurationFrames must be > 0");
        }
        Objects.requireNonNull(sceneMarkers, "sceneMarkers");
        Objects.requireNonNull(selectedMarkerFrames, "selectedMarkerFrames");
        Objects.requireNonNull(tracks, "tracks");
        Objects.requireNonNull(fixedEnd, "fixedEnd");
        if (!Double.isFinite(scaleFactor) || scaleFactor <= 0.0) {
            throw new IllegalArgumentException("scaleFactor must be positive and finite");
        }
        sceneMarkers = Map.copyOf(sceneMarkers);
        selectedMarkerFrames = List.copyOf(selectedMarkerFrames);
        tracks = List.copyOf(tracks);
    }
}
