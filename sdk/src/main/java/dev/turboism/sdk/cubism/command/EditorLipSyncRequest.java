package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.AnimationLipSyncEffect;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * Configures lip-sync effect options and optional event-driven audio keyframe baking on a
 * motion-exportable track ({@code LIVE2D_MODEL} or {@code MOC3}) in the active animation scene
 * without opening a dialog.
 *
 * @param modelTrackName non-blank target Live2D model or MOC3 track name
 * @param invert whether to invert lip-sync output values
 * @param relative whether to apply lip-sync values relatively
 * @param parameterIds optional list of Live2D parameter IDs to bind to the lip-sync effect (empty leaves existing bindings unchanged)
 * @param soundTrackName optional target sound or nested scene track name to bind via {@code syncTrackGuid} (empty leaves existing binding unchanged)
 * @param effectLevel optional lip-sync effect level in {@code [0.0, 100.0]} ({@code ATTR_EFFECT_LEVEL})
 * @param lipSyncBase optional lip-sync base threshold in {@code [0.0, 1.0]} ({@code ATTR_LIP_SYNC_BASE})
 * @param lipSyncScale optional lip-sync scale multiplier in {@code [-4.0, 4.0]} ({@code ATTR_LIP_SYNC_SCALE})
 * @param soundLevel optional lip-sync sound level in {@code [0.0, 1.0]} ({@code ATTR_SOUND_LEVEL})
 * @param targetFrame frame index used for static lip-sync attribute writes (defaults to {@code 0})
 * @param bakeAudioKeyframes whether to sample the synchronized sound track's {@code MovieSoundLevel} and bake {@code ATTR_SOUND_LEVEL} keyframes
 * @param bakeStartFrame optional inclusive start frame for audio keyframe baking (empty uses the sound track's start frame)
 * @param bakeEndFrame optional inclusive end frame for audio keyframe baking (empty uses the sound track's end frame)
 * @param bakeFrameStep positive frame interval between baked audio keyframes (defaults to native {@code 2})
 * @param volumeType optional audio volume sampling mode ({@link AnimationLipSyncEffect.VolumeType}; empty leaves existing mode unchanged)
 * @param fitCurve whether to apply native Cubism Bezier curve fitting after sampling audio keyframes (defaults to {@code true})
 */
@CubismEditor
public record EditorLipSyncRequest(
        String modelTrackName,
        boolean invert,
        boolean relative,
        List<String> parameterIds,
        Optional<String> soundTrackName,
        Optional<Double> effectLevel,
        Optional<Double> lipSyncBase,
        Optional<Double> lipSyncScale,
        Optional<Double> soundLevel,
        int targetFrame,
        boolean bakeAudioKeyframes,
        OptionalInt bakeStartFrame,
        OptionalInt bakeEndFrame,
        int bakeFrameStep,
        Optional<AnimationLipSyncEffect.VolumeType> volumeType,
        boolean fitCurve)
        implements EditorParameterizedRequest {

    /** Native Cubism Editor default frame step interval for LipSync audio keyframe baking. */
    public static final int DEFAULT_BAKE_FRAME_STEP = 2;

    /**
     * Validates that the model track name is non-blank, normalizes optional fields, and validates
     * attribute ranges and baking parameters.
     *
     * @param modelTrackName non-blank target Live2D model or MOC3 track name
     * @param invert whether to invert lip-sync output values
     * @param relative whether to apply lip-sync values relatively
     * @param parameterIds optional list of Live2D parameter IDs to bind (empty or null leaves existing bindings unchanged)
     * @param soundTrackName optional target sound or nested scene track name to bind (empty or null leaves existing binding unchanged)
     * @param effectLevel optional lip-sync effect level in {@code [0.0, 100.0]}
     * @param lipSyncBase optional lip-sync base threshold in {@code [0.0, 1.0]}
     * @param lipSyncScale optional lip-sync scale multiplier in {@code [-4.0, 4.0]}
     * @param soundLevel optional lip-sync sound level in {@code [0.0, 1.0]}
     * @param targetFrame frame index used for static lip-sync attribute writes
     * @param bakeAudioKeyframes whether to sample the synchronized sound track and bake {@code ATTR_SOUND_LEVEL} keyframes
     * @param bakeStartFrame optional inclusive start frame for audio keyframe baking
     * @param bakeEndFrame optional inclusive end frame for audio keyframe baking
     * @param bakeFrameStep positive frame interval between baked audio keyframes
     * @param volumeType optional audio volume sampling mode
     * @param fitCurve whether to apply native Cubism Bezier curve fitting after sampling audio keyframes
     */
    public EditorLipSyncRequest {
        Objects.requireNonNull(modelTrackName, "modelTrackName");
        modelTrackName = modelTrackName.trim();
        if (modelTrackName.isEmpty()) {
            throw new IllegalArgumentException("modelTrackName must not be blank");
        }
        if (parameterIds == null || parameterIds.isEmpty()) {
            parameterIds = List.of();
        } else {
            final List<String> normalized = new ArrayList<>(parameterIds.size());
            for (String parameterId : parameterIds) {
                Objects.requireNonNull(parameterId, "parameterIds entry");
                final String trimmed = parameterId.trim();
                if (trimmed.isEmpty()) {
                    throw new IllegalArgumentException("parameterIds must not contain blank entries");
                }
                normalized.add(trimmed);
            }
            parameterIds = List.copyOf(normalized);
        }
        soundTrackName = normalizeOptionalName(soundTrackName, "soundTrackName");
        effectLevel = validateOptionalRange(effectLevel, "effectLevel", 0.0, 100.0);
        lipSyncBase = validateOptionalRange(lipSyncBase, "lipSyncBase", 0.0, 1.0);
        lipSyncScale = validateOptionalRange(lipSyncScale, "lipSyncScale", -4.0, 4.0);
        soundLevel = validateOptionalRange(soundLevel, "soundLevel", 0.0, 1.0);
        bakeStartFrame = bakeStartFrame == null ? OptionalInt.empty() : bakeStartFrame;
        bakeEndFrame = bakeEndFrame == null ? OptionalInt.empty() : bakeEndFrame;
        if (bakeStartFrame.isPresent()
                && bakeEndFrame.isPresent()
                && bakeStartFrame.getAsInt() > bakeEndFrame.getAsInt()) {
            throw new IllegalArgumentException("bakeStartFrame must be <= bakeEndFrame");
        }
        if (bakeFrameStep < 1) {
            throw new IllegalArgumentException("bakeFrameStep must be >= 1");
        }
        volumeType = volumeType == null ? Optional.empty() : volumeType;
    }

    /**
     * Backward-compatible constructor enabling native Cubism Bezier curve fitting by default.
     *
     * @param modelTrackName non-blank target Live2D model or MOC3 track name
     * @param invert whether to invert lip-sync output values
     * @param relative whether to apply lip-sync values relatively
     * @param parameterIds optional list of Live2D parameter IDs to bind (empty or null leaves existing bindings unchanged)
     * @param soundTrackName optional target sound or nested scene track name to bind (empty or null leaves existing binding unchanged)
     * @param effectLevel optional lip-sync effect level in {@code [0.0, 100.0]}
     * @param lipSyncBase optional lip-sync base threshold in {@code [0.0, 1.0]}
     * @param lipSyncScale optional lip-sync scale multiplier in {@code [-4.0, 4.0]}
     * @param soundLevel optional lip-sync sound level in {@code [0.0, 1.0]}
     * @param targetFrame frame index used for static lip-sync attribute writes
     * @param bakeAudioKeyframes whether to sample the synchronized sound track and bake {@code ATTR_SOUND_LEVEL} keyframes
     * @param bakeStartFrame optional inclusive start frame for audio keyframe baking
     * @param bakeEndFrame optional inclusive end frame for audio keyframe baking
     * @param bakeFrameStep positive frame interval between baked audio keyframes
     * @param volumeType optional audio volume sampling mode
     */
    public EditorLipSyncRequest(
            final String modelTrackName,
            final boolean invert,
            final boolean relative,
            final List<String> parameterIds,
            final Optional<String> soundTrackName,
            final Optional<Double> effectLevel,
            final Optional<Double> lipSyncBase,
            final Optional<Double> lipSyncScale,
            final Optional<Double> soundLevel,
            final int targetFrame,
            final boolean bakeAudioKeyframes,
            final OptionalInt bakeStartFrame,
            final OptionalInt bakeEndFrame,
            final int bakeFrameStep,
            final Optional<AnimationLipSyncEffect.VolumeType> volumeType) {
        this(
                modelTrackName,
                invert,
                relative,
                parameterIds,
                soundTrackName,
                effectLevel,
                lipSyncBase,
                lipSyncScale,
                soundLevel,
                targetFrame,
                bakeAudioKeyframes,
                bakeStartFrame,
                bakeEndFrame,
                bakeFrameStep,
                volumeType,
                true);
    }

    /**
     * Creates a lip-sync request without changing existing parameter bindings, sound track
     * binding, lip-sync effect attributes, or volume mode, and without baking audio keyframes.
     *
     * @param modelTrackName non-blank target Live2D model or MOC3 track name
     * @param invert whether to invert lip-sync output values
     * @param relative whether to apply lip-sync values relatively
     */
    public EditorLipSyncRequest(final String modelTrackName, final boolean invert, final boolean relative) {
        this(modelTrackName, invert, relative, List.of());
    }

    /**
     * Creates a lip-sync request with optional parameter bindings without changing existing sound
     * track binding, lip-sync effect attributes, or volume mode, and without baking audio keyframes.
     *
     * @param modelTrackName non-blank target Live2D model or MOC3 track name
     * @param invert whether to invert lip-sync output values
     * @param relative whether to apply lip-sync values relatively
     * @param parameterIds optional list of Live2D parameter IDs to bind (empty or null leaves existing bindings unchanged)
     */
    public EditorLipSyncRequest(
            final String modelTrackName,
            final boolean invert,
            final boolean relative,
            final List<String> parameterIds) {
        this(
                modelTrackName,
                invert,
                relative,
                parameterIds,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty());
    }

    /**
     * Backward-compatible constructor applying static attribute writes at frame {@code 0} without
     * audio keyframe baking or volume mode changes.
     *
     * @param modelTrackName non-blank target Live2D model or MOC3 track name
     * @param invert whether to invert lip-sync output values
     * @param relative whether to apply lip-sync values relatively
     * @param parameterIds optional list of Live2D parameter IDs to bind (empty or null leaves existing bindings unchanged)
     * @param soundTrackName optional target sound track name to bind (empty or null leaves existing binding unchanged)
     * @param effectLevel optional lip-sync effect level in {@code [0.0, 100.0]}
     * @param lipSyncBase optional lip-sync base threshold in {@code [0.0, 1.0]}
     * @param lipSyncScale optional lip-sync scale multiplier in {@code [-4.0, 4.0]}
     * @param soundLevel optional lip-sync sound level in {@code [0.0, 1.0]}
     */
    public EditorLipSyncRequest(
            final String modelTrackName,
            final boolean invert,
            final boolean relative,
            final List<String> parameterIds,
            final Optional<String> soundTrackName,
            final Optional<Double> effectLevel,
            final Optional<Double> lipSyncBase,
            final Optional<Double> lipSyncScale,
            final Optional<Double> soundLevel) {
        this(
                modelTrackName,
                invert,
                relative,
                parameterIds,
                soundTrackName,
                effectLevel,
                lipSyncBase,
                lipSyncScale,
                soundLevel,
                0,
                false,
                OptionalInt.empty(),
                OptionalInt.empty(),
                DEFAULT_BAKE_FRAME_STEP,
                Optional.empty());
    }

    private static Optional<String> normalizeOptionalName(final Optional<String> value, final String fieldName) {
        if (value == null || value.isEmpty()) {
            return Optional.empty();
        }
        final String trimmed = value.get().trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
        return Optional.of(trimmed);
    }

    private static Optional<Double> validateOptionalRange(
            final Optional<Double> value, final String fieldName, final double min, final double max) {
        if (value == null || value.isEmpty()) {
            return Optional.empty();
        }
        final double number = value.get();
        if (!Double.isFinite(number) || number < min || number > max) {
            throw new IllegalArgumentException(fieldName + " must be finite and within [" + min + ", " + max + "]");
        }
        return value;
    }

    /**
     * @return the parameterized command this request drives: lip-sync settings
     */
    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.LIPSYNC;
    }
}
