package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;

/**
 * Configures the active model canvas dimensions in pixels.
 *
 * @param widthPixels the width pixels
 * @param heightPixels the height pixels
 */
@CubismEditor
public record EditorCanvasSettingsRequest(int widthPixels, int heightPixels) implements EditorParameterizedRequest {
    /**
     * Host-verified bounds: the native canvas dialog rejects values below 16 and clamps above 30000.
     *
     * @param widthPixels the width pixels
     * @param heightPixels the height pixels
     */
    public EditorCanvasSettingsRequest {
        if (widthPixels < 16 || heightPixels < 16 || widthPixels > 30_000 || heightPixels > 30_000) {
            throw new IllegalArgumentException("canvas dimensions must be between 16 and 30000 pixels");
        }
    }

    /** @return the parameterized command this request drives: the model setting dialog */
    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.MODEL_SETTING;
    }

    /** @return the host command identifier of {@link #command()}, for logging and dispatch */
    @Override
    public String commandId() {
        return command().id();
    }
}
