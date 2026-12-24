package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;

/**
 * Invokes the verified Cubism Editor deformer validation delegate across all reviewed 5.0–5.3 releases.
 */
@CubismEditor
public record EditorValidateDeformerDialogRequest() implements EditorParameterizedRequest {

    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.VALIDATE_DEFORMER_DIALOG;
    }
}
