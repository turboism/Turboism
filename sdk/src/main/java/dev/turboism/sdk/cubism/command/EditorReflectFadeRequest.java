package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Reflects fade-in and/or fade-out settings from a single Live2D model track in the active
 * animation scene to other scenes in the same animation project without opening a dialog
 * (supported on Cubism Editor 5.3.00 and later).
 *
 * @param applyFadeIn whether to reflect fade-in durations
 * @param applyFadeOut whether to reflect fade-out durations
 * @param sourceModelTrackName optional source Live2D model track name; when empty, requires a
 *     single selected Live2D model track in the active scene
 * @param targetSceneNames optional target scene names to synchronize; when empty, reflects to all
 *     other scenes in the active animation project
 */
@CubismEditor
public record EditorReflectFadeRequest(
        boolean applyFadeIn, boolean applyFadeOut, Optional<String> sourceModelTrackName, List<String> targetSceneNames)
        implements EditorParameterizedRequest {

    /**
     * Validates that at least one fade direction is selected and normalizes optional track/scene
     * filters.
     *
     * @param applyFadeIn whether to reflect fade-in durations
     * @param applyFadeOut whether to reflect fade-out durations
     * @param sourceModelTrackName optional source Live2D model track name (null or empty uses the
     *     single selected model track)
     * @param targetSceneNames optional target scene names (null or empty reflects to all other
     *     scenes)
     */
    public EditorReflectFadeRequest {
        if (!applyFadeIn && !applyFadeOut) {
            throw new IllegalArgumentException("at least one of applyFadeIn or applyFadeOut must be true");
        }
        sourceModelTrackName = normalizeOptionalName(sourceModelTrackName, "sourceModelTrackName");
        if (targetSceneNames == null || targetSceneNames.isEmpty()) {
            targetSceneNames = List.of();
        } else {
            final List<String> normalized = new ArrayList<>(targetSceneNames.size());
            for (String sceneName : targetSceneNames) {
                Objects.requireNonNull(sceneName, "targetSceneNames entry");
                final String trimmed = sceneName.trim();
                if (trimmed.isEmpty()) {
                    throw new IllegalArgumentException("targetSceneNames must not contain blank entries");
                }
                normalized.add(trimmed);
            }
            targetSceneNames = List.copyOf(normalized);
        }
    }

    /**
     * Creates a reflect-fade request using the single selected Live2D model track and reflecting to
     * all other scenes in the active animation project.
     *
     * @param applyFadeIn whether to reflect fade-in durations
     * @param applyFadeOut whether to reflect fade-out durations
     */
    public EditorReflectFadeRequest(final boolean applyFadeIn, final boolean applyFadeOut) {
        this(applyFadeIn, applyFadeOut, Optional.empty(), List.of());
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

    /**
     * @return the parameterized command this request drives: reflect fade settings
     */
    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.REFLECT_FADE;
    }
}
