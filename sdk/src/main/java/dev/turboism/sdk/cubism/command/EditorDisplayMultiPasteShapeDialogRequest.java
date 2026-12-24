package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;

/**
 * Updates the Cubism Editor multi-paste shape dialog preference without opening a modal UI.
 *
 * @param enabled {@code true} to enable the multi-paste shape dialog mode, {@code false} to disable it
 */
@CubismEditor(from = "5.2.00")
public record EditorDisplayMultiPasteShapeDialogRequest(boolean enabled) implements EditorParameterizedRequest {

    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.DISPLAY_MULTI_PASTE_SHAPE_DIALOG;
    }
}
