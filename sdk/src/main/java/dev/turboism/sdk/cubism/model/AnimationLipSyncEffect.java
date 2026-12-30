package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Snapshot of a timeline LipSync effect ({@code CMvEffect_LipSync}) attached to a
 * motion-exportable track ({@link AnimationTrackKind#LIVE2D_MODEL} or
 * {@link AnimationTrackKind#MOC3}).
 *
 * <p>Unlike {@link EffectParameterGroups}, which models {@code .model3.json} parameter groups on a
 * model document, this record represents the Animator timeline effect instance, its target
 * parameter list, optional synchronized sound track guid, inversion/relativity flags, and audio
 * volume sampling mode.</p>
 *
 * @param active whether the LipSync timeline effect is enabled
 * @param name display name of the LipSync timeline effect
 * @param targetParameterIds ordered list of target model parameters driven by the LipSync effect
 * @param syncTrackGuid optional guid of the synchronized sound track driving this LipSync effect
 * @param invert whether the LipSync effect value is inverted
 * @param relative whether the LipSync effect applies relative to the base parameter curve
 * @param volumeType audio volume mode used when sampling synchronized sound tracks
 */
@CubismEditor
public record AnimationLipSyncEffect(
        boolean active,
        String name,
        List<ParameterId> targetParameterIds,
        Optional<String> syncTrackGuid,
        boolean invert,
        boolean relative,
        VolumeType volumeType) {

    /**
     * Audio volume sampling mode for timeline LipSync ({@code CMvEffect_LipSync}).
     */
    @CubismEditor
    public enum VolumeType {
        /** Uses the sound track's output volume after track volume/mute processing ({@code VOLUME_TYPE_TRACK_OUTPUT}). */
        TRACK_OUTPUT,
        /** Uses the raw sound source volume without track volume/mute attenuation ({@code VOLUME_TYPE_SOUND_SOURCE}). */
        SOUND_SOURCE
    }

    /**
     * Validates and defensively copies the LipSync timeline effect fields.
     *
     * @param active whether the LipSync timeline effect is enabled
     * @param name display name of the LipSync timeline effect
     * @param targetParameterIds ordered list of target model parameters driven by the LipSync effect
     * @param syncTrackGuid optional guid of the synchronized sound track driving this LipSync effect
     * @param invert whether the LipSync effect value is inverted
     * @param relative whether the LipSync effect applies relative to the base parameter curve
     * @param volumeType audio volume mode used when sampling synchronized sound tracks
     */
    public AnimationLipSyncEffect {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(targetParameterIds, "targetParameterIds");
        Objects.requireNonNull(syncTrackGuid, "syncTrackGuid");
        Objects.requireNonNull(volumeType, "volumeType");
        if (syncTrackGuid.isPresent() && syncTrackGuid.get().isBlank()) {
            throw new IllegalArgumentException("syncTrackGuid must be non-blank when present");
        }
        targetParameterIds = List.copyOf(targetParameterIds);
    }

    /**
     * Backward-compatible constructor defaulting {@link #volumeType()} to
     * {@link VolumeType#TRACK_OUTPUT}.
     *
     * @param active whether the LipSync timeline effect is enabled
     * @param name display name of the LipSync timeline effect
     * @param targetParameterIds ordered list of target model parameters driven by the LipSync effect
     * @param syncTrackGuid optional guid of the synchronized sound track driving this LipSync effect
     * @param invert whether the LipSync effect value is inverted
     * @param relative whether the LipSync effect applies relative to the base parameter curve
     */
    public AnimationLipSyncEffect(
            final boolean active,
            final String name,
            final List<ParameterId> targetParameterIds,
            final Optional<String> syncTrackGuid,
            final boolean invert,
            final boolean relative) {
        this(active, name, targetParameterIds, syncTrackGuid, invert, relative, VolumeType.TRACK_OUTPUT);
    }
}
