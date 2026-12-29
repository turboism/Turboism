package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Scene-level request for {@link AnimationScene#retimeSelection(AnimationSelectionRetimeRequest)}
 * and {@link AnimationScene#planSelectionRetime(AnimationSelectionRetimeRequest)}.
 *
 * @param selectedKeyframesByAttributeGuid map from attribute GUID to explicit selected frame indices
 * @param selectedMarkerFrames explicit selected scene marker frame indices
 * @param selectedUserDataEventFramesByTrackGuid map from track GUID to explicit selected user-data event frames
 * @param fixedEnd fixed anchor endpoint ({@link AnimationRetimeAnchor#EARLIEST} or {@link AnimationRetimeAnchor#LATEST})
 * @param scaleFactor positive finite affine scale factor
 * @param intervalPresetsByAttributeGuid optional map from attribute GUID to source-start-frame easing presets
 */
@CubismEditor
public record AnimationSelectionRetimeRequest(
        Map<String, List<Integer>> selectedKeyframesByAttributeGuid,
        List<Integer> selectedMarkerFrames,
        Map<String, List<Integer>> selectedUserDataEventFramesByTrackGuid,
        AnimationRetimeAnchor fixedEnd,
        double scaleFactor,
        Map<String, Map<Integer, AnimationEasingPreset>> intervalPresetsByAttributeGuid) {

    /**
     * Validates and defensively copies request fields.
     *
     * @param selectedKeyframesByAttributeGuid map from attribute GUID to explicit selected frame indices
     * @param selectedMarkerFrames explicit selected scene marker frame indices
     * @param selectedUserDataEventFramesByTrackGuid map from track GUID to explicit selected user-data event frames
     * @param fixedEnd fixed anchor endpoint
     * @param scaleFactor positive finite affine scale factor
     * @param intervalPresetsByAttributeGuid optional map from attribute GUID to source-start-frame easing presets
     */
    public AnimationSelectionRetimeRequest {
        Objects.requireNonNull(selectedKeyframesByAttributeGuid, "selectedKeyframesByAttributeGuid");
        Objects.requireNonNull(selectedMarkerFrames, "selectedMarkerFrames");
        Objects.requireNonNull(selectedUserDataEventFramesByTrackGuid, "selectedUserDataEventFramesByTrackGuid");
        Objects.requireNonNull(fixedEnd, "fixedEnd");
        Objects.requireNonNull(intervalPresetsByAttributeGuid, "intervalPresetsByAttributeGuid");
        if (!Double.isFinite(scaleFactor) || scaleFactor <= 0.0) {
            throw new IllegalArgumentException("scaleFactor must be positive and finite");
        }
        selectedKeyframesByAttributeGuid = copyFrameListMap(selectedKeyframesByAttributeGuid);
        selectedMarkerFrames = List.copyOf(selectedMarkerFrames);
        selectedUserDataEventFramesByTrackGuid = copyFrameListMap(selectedUserDataEventFramesByTrackGuid);
        final Map<String, Map<Integer, AnimationEasingPreset>> copiedPresets = new LinkedHashMap<>();
        for (final Map.Entry<String, Map<Integer, AnimationEasingPreset>> entry :
                intervalPresetsByAttributeGuid.entrySet()) {
            Objects.requireNonNull(entry.getKey(), "attributeGuid");
            Objects.requireNonNull(entry.getValue(), "intervalPresets");
            copiedPresets.put(entry.getKey(), Map.copyOf(entry.getValue()));
        }
        intervalPresetsByAttributeGuid = Map.copyOf(copiedPresets);
    }

    /**
     * Convenience constructor without explicit per-interval easing presets.
     *
     * @param selectedKeyframesByAttributeGuid selected keyframes per attribute GUID
     * @param selectedMarkerFrames selected scene marker frames
     * @param selectedUserDataEventFramesByTrackGuid selected user-data event frames per track GUID
     * @param fixedEnd fixed anchor endpoint
     * @param scaleFactor positive finite scale factor
     */
    public AnimationSelectionRetimeRequest(
            final Map<String, List<Integer>> selectedKeyframesByAttributeGuid,
            final List<Integer> selectedMarkerFrames,
            final Map<String, List<Integer>> selectedUserDataEventFramesByTrackGuid,
            final AnimationRetimeAnchor fixedEnd,
            final double scaleFactor) {
        this(
                selectedKeyframesByAttributeGuid,
                selectedMarkerFrames,
                selectedUserDataEventFramesByTrackGuid,
                fixedEnd,
                scaleFactor,
                Map.of());
    }

    private static Map<String, List<Integer>> copyFrameListMap(final Map<String, List<Integer>> source) {
        final Map<String, List<Integer>> copy = new LinkedHashMap<>();
        for (final Map.Entry<String, List<Integer>> entry : source.entrySet()) {
            Objects.requireNonNull(entry.getKey(), "guid");
            Objects.requireNonNull(entry.getValue(), "frames");
            copy.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        return Map.copyOf(copy);
    }
}
