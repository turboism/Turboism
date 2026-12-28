package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable read snapshot for one Form Animation object track, bundling its keyframes/diagnostics,
 * optional time-remapping easing curve attribute, and optional sampled interpolated form state.
 *
 * @param track projected Form Animation object track with keyframes and diagnostics
 * @param timeRemappingAttribute optional time-remapping easing curve attribute ({@code CMvAttrF})
 * @param interpolatedFormState optional interpolated form state evaluated at the requested sample
 *     frame, or empty when no sample frame was requested or interpolation was unavailable
 */
@CubismEditor
public record AnimationFormObjectSnapshot(
        AnimationFormObjectTrack track,
        Optional<AnimationAttribute> timeRemappingAttribute,
        Optional<AnimationFormState> interpolatedFormState) {

    /**
     * Validates non-null snapshot components.
     *
     * @param track projected Form Animation object track
     * @param timeRemappingAttribute optional time-remapping easing curve attribute
     * @param interpolatedFormState optional sampled interpolated form state
     */
    public AnimationFormObjectSnapshot {
        Objects.requireNonNull(track, "track");
        timeRemappingAttribute = Objects.requireNonNull(timeRemappingAttribute, "timeRemappingAttribute");
        interpolatedFormState = Objects.requireNonNull(interpolatedFormState, "interpolatedFormState");
    }
}
