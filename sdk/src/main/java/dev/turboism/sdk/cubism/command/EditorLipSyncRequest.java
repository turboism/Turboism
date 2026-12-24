package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Configures lip-sync effect options on a model track in the active animation scene without
 * opening a dialog.
 *
 * @param modelTrackName non-blank target Live2D model track name
 * @param invert whether to invert lip-sync output values
 * @param relative whether to apply lip-sync values relatively
 */
@CubismEditor
public record EditorLipSyncRequest(String modelTrackName, boolean invert, boolean relative)
        implements EditorParameterizedRequest {

    /**
     * Validates that the model track name is non-blank.
     *
     * @param modelTrackName non-blank target Live2D model track name
     * @param invert whether to invert lip-sync output values
     * @param relative whether to apply lip-sync values relatively
     */
    public EditorLipSyncRequest {
        Objects.requireNonNull(modelTrackName, "modelTrackName");
        modelTrackName = modelTrackName.trim();
        if (modelTrackName.isEmpty()) {
            throw new IllegalArgumentException("modelTrackName must not be blank");
        }
    }

    /**
     * @return the parameterized command this request drives: lip-sync settings
     */
    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.LIPSYNC;
    }
}
