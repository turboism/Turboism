package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;

/**
 * Reorganizes and validates the active model's {@code ModelViewerSetting} track-cursor settings
 * without blocking on a modal viewer window.
 *
 * @param reorganizeTrackCursorSettings whether to reorganize track-cursor settings against current model parameters
 */
@CubismEditor
public record EditorShowViewerRequest(boolean reorganizeTrackCursorSettings) implements EditorParameterizedRequest {

    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.SHOW_VIEWER;
    }
}
