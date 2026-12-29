package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Summary returned by {@link AnimationScene#retimeSelection(AnimationSelectionRetimeRequest)}.
 *
 * @param anchorFrame fixed anchor frame around which selected items were scaled
 * @param scaleFactor applied scale factor
 * @param fixedEnd fixed anchor endpoint
 * @param affectedAttributes count of attributes updated
 * @param movedKeyframes count of selected keyframes retimed
 * @param movedMarkers count of scene markers retimed
 * @param movedUserDataEvents count of track user-data events retimed
 */
@CubismEditor
public record AnimationSelectionRetimeResult(
        int anchorFrame,
        double scaleFactor,
        AnimationRetimeAnchor fixedEnd,
        int affectedAttributes,
        int movedKeyframes,
        int movedMarkers,
        int movedUserDataEvents) {

    /**
     * Validates result fields.
     *
     * @param anchorFrame fixed anchor frame around which selected items were scaled
     * @param scaleFactor applied scale factor
     * @param fixedEnd fixed anchor endpoint
     * @param affectedAttributes count of attributes updated
     * @param movedKeyframes count of selected keyframes retimed
     * @param movedMarkers count of scene markers retimed
     * @param movedUserDataEvents count of track user-data events retimed
     */
    public AnimationSelectionRetimeResult {
        if (!Double.isFinite(scaleFactor) || scaleFactor <= 0.0) {
            throw new IllegalArgumentException("scaleFactor must be positive and finite");
        }
        Objects.requireNonNull(fixedEnd, "fixedEnd");
        if (affectedAttributes < 0 || movedKeyframes < 0 || movedMarkers < 0 || movedUserDataEvents < 0) {
            throw new IllegalArgumentException("counts must be non-negative");
        }
    }
}
