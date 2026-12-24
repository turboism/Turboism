package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;

/**
 * Invokes the verified Cubism Editor {@code CubismIdConverter} model ID conversion delegate on the
 * active view context across all reviewed 5.0–5.3 releases.
 */
@CubismEditor
public record EditorConvertIdModelRequest() implements EditorParameterizedRequest {

    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.CONVERT_ID_MODEL;
    }
}
