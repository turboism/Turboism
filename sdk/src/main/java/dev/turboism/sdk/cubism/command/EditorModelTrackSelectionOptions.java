package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Typed options for {@link EditorFileCommand#REPLACE_MODEL} and
 * {@link EditorFileCommand#REPLACE_MODEL_RESOURCE}, selecting the target Live2D model track.
 *
 * @param targetTrack target Live2D model track inside the active animation scene
 */
@CubismEditor
public record EditorModelTrackSelectionOptions(EditorModelTrackTarget targetTrack) implements EditorFileCommandOptions {

    /**
     * Validates that the target track selector is non-null.
     *
     * @param targetTrack target Live2D model track inside the active animation scene
     * @throws NullPointerException when {@code targetTrack} is {@code null}
     */
    public EditorModelTrackSelectionOptions {
        targetTrack = Objects.requireNonNull(targetTrack, "targetTrack");
    }

    @Override
    public boolean supports(final EditorFileCommand command) {
        return command == EditorFileCommand.REPLACE_MODEL || command == EditorFileCommand.REPLACE_MODEL_RESOURCE;
    }
}
