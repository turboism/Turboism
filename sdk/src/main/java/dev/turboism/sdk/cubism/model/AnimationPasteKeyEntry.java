package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * One keyframe payload entry for offset pasting with incoming Bezier segments via
 * {@link AnimationCurveTools#planBezierKeyPaste(AnimationBezierKeyPastePlanRequest)} or
 * {@link AnimationScene#pasteKeysWithCurves(AnimationBezierKeyPasteRequest)}.
 *
 * <p>Each entry must identify its destination either by {@code attributeGuid} or by
 * {@code (trackGuid, parameterId)} (for automatic creation/activation of {@code live2dParam_}
 * parameter attributes on {@link AnimationTrackKind#LIVE2D_MODEL} tracks), and must carry either
 * a finite scalar {@code value} or a finite {@code pointValue}.</p>
 *
 * @param trackGuid target track GUID
 * @param attributeGuid optional target attribute GUID
 * @param parameterId optional target Live2D model parameter ID
 * @param sourceFrame source frame index (target frame is {@code sourceFrame + offsetFrame})
 * @param value optional finite scalar value (for FLOAT/INTEGER attributes)
 * @param pointValue optional 2D point value (for POINT attributes)
 * @param incomingSegment optional incoming curve segment from the preceding keyframe into this keyframe
 * @param outgoingCurveType optional outgoing curve type for this keyframe
 * @param outHandle optional source-space outgoing Bezier handle for this keyframe
 * @param forceFixSmoothHandle optional Bezier smooth-handle collinearity lock flag
 * @param pointCorner optional spatial corner flag for POINT keyframes
 */
@CubismEditor
public record AnimationPasteKeyEntry(
        String trackGuid,
        Optional<String> attributeGuid,
        Optional<ParameterId> parameterId,
        int sourceFrame,
        OptionalDouble value,
        Optional<Point2> pointValue,
        Optional<AnimationIncomingSegment> incomingSegment,
        Optional<AnimationCurveType> outgoingCurveType,
        Optional<AnimationBezierHandle> outHandle,
        Optional<Boolean> forceFixSmoothHandle,
        Optional<Boolean> pointCorner) {

    /**
     * Creates a paste key entry without an explicit spatial point corner flag.
     *
     * @param trackGuid target track GUID
     * @param attributeGuid optional target attribute GUID
     * @param parameterId optional target Live2D model parameter ID
     * @param sourceFrame source frame index
     * @param value optional finite scalar value
     * @param pointValue optional 2D point value
     * @param incomingSegment optional incoming curve segment
     * @param outgoingCurveType optional outgoing curve type
     * @param outHandle optional source-space outgoing Bezier handle
     * @param forceFixSmoothHandle optional Bezier smooth-handle collinearity lock flag
     */
    public AnimationPasteKeyEntry(
            final String trackGuid,
            final Optional<String> attributeGuid,
            final Optional<ParameterId> parameterId,
            final int sourceFrame,
            final OptionalDouble value,
            final Optional<Point2> pointValue,
            final Optional<AnimationIncomingSegment> incomingSegment,
            final Optional<AnimationCurveType> outgoingCurveType,
            final Optional<AnimationBezierHandle> outHandle,
            final Optional<Boolean> forceFixSmoothHandle) {
        this(
                trackGuid,
                attributeGuid,
                parameterId,
                sourceFrame,
                value,
                pointValue,
                incomingSegment,
                outgoingCurveType,
                outHandle,
                forceFixSmoothHandle,
                Optional.empty());
    }

    /**
     * Validates paste key entry fields.
     *
     * @param trackGuid target track GUID
     * @param attributeGuid optional target attribute GUID
     * @param parameterId optional target Live2D model parameter ID
     * @param sourceFrame source frame index
     * @param value optional finite scalar value
     * @param pointValue optional 2D point value
     * @param incomingSegment optional incoming curve segment
     * @param outgoingCurveType optional outgoing curve type
     * @param outHandle optional source-space outgoing Bezier handle
     * @param forceFixSmoothHandle optional Bezier smooth-handle collinearity lock flag
     * @param pointCorner optional spatial corner flag for POINT keyframes
     */
    public AnimationPasteKeyEntry {
        if (trackGuid == null || trackGuid.isBlank()) {
            throw new IllegalArgumentException("trackGuid must be non-blank");
        }
        Objects.requireNonNull(attributeGuid, "attributeGuid");
        Objects.requireNonNull(parameterId, "parameterId");
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(pointValue, "pointValue");
        Objects.requireNonNull(incomingSegment, "incomingSegment");
        Objects.requireNonNull(outgoingCurveType, "outgoingCurveType");
        Objects.requireNonNull(outHandle, "outHandle");
        Objects.requireNonNull(forceFixSmoothHandle, "forceFixSmoothHandle");
        Objects.requireNonNull(pointCorner, "pointCorner");
        if (attributeGuid.isEmpty() && parameterId.isEmpty()) {
            throw new IllegalArgumentException("either attributeGuid or parameterId must be present");
        }
        if (attributeGuid.isPresent() && attributeGuid.get().isBlank()) {
            throw new IllegalArgumentException("attributeGuid must be non-blank when present");
        }
        if (value.isPresent() == pointValue.isPresent()) {
            throw new IllegalArgumentException("exactly one of value or pointValue must be present");
        }
        if (value.isPresent() && !Double.isFinite(value.getAsDouble())) {
            throw new IllegalArgumentException("value must be finite");
        }
        if (pointValue.isPresent()) {
            final Point2 pt = pointValue.get();
            if (!Float.isFinite(pt.x()) || !Float.isFinite(pt.y())) {
                throw new IllegalArgumentException("pointValue coordinates must be finite");
            }
        }
    }
}
