package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Configures lip-sync effect options on a model track in the active animation scene without
 * opening a dialog.
 *
 * @param modelTrackName non-blank target Live2D model track name
 * @param invert whether to invert lip-sync output values
 * @param relative whether to apply lip-sync values relatively
 * @param parameterIds optional list of Live2D parameter IDs to bind to the lip-sync effect (empty leaves existing bindings unchanged)
 * @param soundTrackName optional target sound track name to bind via {@code syncTrackGuid} (empty leaves existing binding unchanged)
 * @param effectLevel optional lip-sync effect level in {@code [0.0, 100.0]} ({@code ATTR_EFFECT_LEVEL})
 * @param lipSyncBase optional lip-sync base threshold in {@code [0.0, 1.0]} ({@code ATTR_LIP_SYNC_BASE})
 * @param lipSyncScale optional lip-sync scale multiplier in {@code [-4.0, 4.0]} ({@code ATTR_LIP_SYNC_SCALE})
 * @param soundLevel optional lip-sync sound level in {@code [0.0, 1.0]} ({@code ATTR_SOUND_LEVEL})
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
        Optional<Double> soundLevel)
        implements EditorParameterizedRequest {

    /**
     * Validates that the model track name is non-blank, normalizes optional parameter IDs and
     * sound track name, and validates optional lip-sync attribute ranges.
     *
     * @param modelTrackName non-blank target Live2D model track name
     * @param invert whether to invert lip-sync output values
     * @param relative whether to apply lip-sync values relatively
     * @param parameterIds optional list of Live2D parameter IDs to bind (empty or null leaves existing bindings unchanged)
     * @param soundTrackName optional target sound track name to bind (empty or null leaves existing binding unchanged)
     * @param effectLevel optional lip-sync effect level in {@code [0.0, 100.0]}
     * @param lipSyncBase optional lip-sync base threshold in {@code [0.0, 1.0]}
     * @param lipSyncScale optional lip-sync scale multiplier in {@code [-4.0, 4.0]}
     * @param soundLevel optional lip-sync sound level in {@code [0.0, 1.0]}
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
    }

    /**
     * Creates a lip-sync request without changing existing parameter bindings, sound track
     * binding, or lip-sync effect attributes.
     *
     * @param modelTrackName non-blank target Live2D model track name
     * @param invert whether to invert lip-sync output values
     * @param relative whether to apply lip-sync values relatively
     */
    public EditorLipSyncRequest(final String modelTrackName, final boolean invert, final boolean relative) {
        this(modelTrackName, invert, relative, List.of());
    }

    /**
     * Creates a lip-sync request with optional parameter bindings without changing existing sound
     * track binding or lip-sync effect attributes.
     *
     * @param modelTrackName non-blank target Live2D model track name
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
