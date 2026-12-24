package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Snapshot of a timeline LipSync effect ({@code CMvEffect_LipSync}) attached to a
 * {@link AnimationTrackKind#LIVE2D_MODEL} track.
 *
 * <p>Unlike {@link EffectParameterGroups}, which models {@code .model3.json} parameter groups on a
 * model document, this record represents the Animator timeline effect instance, its target
 * parameter list, optional synchronized sound track guid, and inversion/relativity flags.</p>
 *
 * @param active whether the LipSync timeline effect is enabled
 * @param name display name of the LipSync timeline effect
 * @param targetParameterIds ordered list of target model parameters driven by the LipSync effect
 * @param syncTrackGuid optional guid of the synchronized sound track driving this LipSync effect
 * @param invert whether the LipSync effect value is inverted
 * @param relative whether the LipSync effect applies relative to the base parameter curve
 */
@CubismEditor
public record AnimationLipSyncEffect(
        boolean active,
        String name,
        List<ParameterId> targetParameterIds,
        Optional<String> syncTrackGuid,
        boolean invert,
        boolean relative) {

    /**
     * Validates and defensively copies the LipSync timeline effect fields.
     *
     * @param active whether the LipSync timeline effect is enabled
     * @param name display name of the LipSync timeline effect
     * @param targetParameterIds ordered list of target model parameters driven by the LipSync effect
     * @param syncTrackGuid optional guid of the synchronized sound track driving this LipSync effect
     * @param invert whether the LipSync effect value is inverted
     * @param relative whether the LipSync effect applies relative to the base parameter curve
     */
    public AnimationLipSyncEffect {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(targetParameterIds, "targetParameterIds");
        Objects.requireNonNull(syncTrackGuid, "syncTrackGuid");
        if (syncTrackGuid.isPresent() && syncTrackGuid.get().isBlank()) {
            throw new IllegalArgumentException("syncTrackGuid must be non-blank when present");
        }
        targetParameterIds = List.copyOf(targetParameterIds);
    }
}
