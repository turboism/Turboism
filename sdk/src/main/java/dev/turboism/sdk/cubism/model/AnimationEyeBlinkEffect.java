package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.List;
import java.util.Objects;

/**
 * Snapshot of a timeline EyeBlink effect ({@code CMvEffect_EyeBlink}) attached to a
 * {@link AnimationTrackKind#LIVE2D_MODEL} track.
 *
 * <p>Unlike {@link EffectParameterGroups}, which models {@code .model3.json} parameter groups on a
 * model document, this record represents the Animator timeline effect instance and its active
 * state, target parameter list, and inversion/relativity flags.</p>
 *
 * @param active whether the EyeBlink timeline effect is enabled
 * @param name display name of the EyeBlink timeline effect
 * @param targetParameterIds ordered list of target model parameters driven by the EyeBlink effect
 * @param invert whether the EyeBlink effect value is inverted
 * @param relative whether the EyeBlink effect applies relative to the base parameter curve
 */
@CubismEditor
public record AnimationEyeBlinkEffect(
        boolean active, String name, List<ParameterId> targetParameterIds, boolean invert, boolean relative) {

    /**
     * Validates and defensively copies the EyeBlink timeline effect fields.
     *
     * @param active whether the EyeBlink timeline effect is enabled
     * @param name display name of the EyeBlink timeline effect
     * @param targetParameterIds ordered list of target model parameters driven by the EyeBlink effect
     * @param invert whether the EyeBlink effect value is inverted
     * @param relative whether the EyeBlink effect applies relative to the base parameter curve
     */
    public AnimationEyeBlinkEffect {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(targetParameterIds, "targetParameterIds");
        targetParameterIds = List.copyOf(targetParameterIds);
    }
}
