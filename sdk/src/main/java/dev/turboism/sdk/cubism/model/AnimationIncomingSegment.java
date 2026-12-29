package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;

/**
 * Incoming curve segment metadata attached to an {@link AnimationPasteKeyEntry}, describing how
 * the segment leading from the preceding keyframe into the pasted keyframe should be interpolated.
 *
 * @param curveType outgoing curve type to assign on the preceding keyframe
 * @param easingPreset optional easing preset to recompute handles across the new interval endpoints
 * @param prevOutHandle optional source-space outgoing Bezier handle on the preceding keyframe (translated by {@code offsetFrame} when free)
 * @param inHandle optional source-space incoming Bezier handle on the pasted keyframe (translated by {@code offsetFrame} when free)
 * @param restrictedThirds when {@code true} and {@code easingPreset} is empty, places Bezier handle frames at 1/3 and 2/3 of the new interval
 */
@CubismEditor
public record AnimationIncomingSegment(
        AnimationCurveType curveType,
        Optional<AnimationEasingPreset> easingPreset,
        Optional<AnimationBezierHandle> prevOutHandle,
        Optional<AnimationBezierHandle> inHandle,
        boolean restrictedThirds) {

    /**
     * Validates incoming segment fields.
     *
     * @param curveType outgoing curve type to assign on the preceding keyframe
     * @param easingPreset optional easing preset to recompute handles across the new interval endpoints
     * @param prevOutHandle optional source-space outgoing Bezier handle on the preceding keyframe
     * @param inHandle optional source-space incoming Bezier handle on the pasted keyframe
     * @param restrictedThirds when {@code true} and {@code easingPreset} is empty, places handles at 1/3 and 2/3 of the interval
     */
    public AnimationIncomingSegment {
        Objects.requireNonNull(curveType, "curveType");
        Objects.requireNonNull(easingPreset, "easingPreset");
        Objects.requireNonNull(prevOutHandle, "prevOutHandle");
        Objects.requireNonNull(inHandle, "inHandle");
    }

    /**
     * Creates an incoming segment backed by a named {@link AnimationEasingPreset}.
     *
     * @param preset easing preset to map onto the target interval
     * @return incoming segment descriptor
     */
    public static AnimationIncomingSegment preset(final AnimationEasingPreset preset) {
        return new AnimationIncomingSegment(
                AnimationCurveType.BEZIER,
                Optional.of(Objects.requireNonNull(preset, "preset")),
                Optional.empty(),
                Optional.empty(),
                false);
    }

    /**
     * Creates a free cubic-Bezier incoming segment with explicit source-space handles.
     *
     * @param prevOutHandle source-space outgoing handle on the preceding keyframe
     * @param inHandle source-space incoming handle on the pasted keyframe
     * @return incoming segment descriptor
     */
    public static AnimationIncomingSegment freeBezier(
            final AnimationBezierHandle prevOutHandle, final AnimationBezierHandle inHandle) {
        return new AnimationIncomingSegment(
                AnimationCurveType.BEZIER,
                Optional.empty(),
                Optional.ofNullable(prevOutHandle),
                Optional.ofNullable(inHandle),
                false);
    }
}
