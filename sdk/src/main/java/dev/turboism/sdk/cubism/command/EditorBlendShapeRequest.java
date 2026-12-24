package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;

/**
 * Executes the verified {@code CModelingEditMode_Main.blendShape()} operation on the active
 * modeling selection without opening a dialog.
 */
@CubismEditor
public record EditorBlendShapeRequest() implements EditorParameterizedRequest {

    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.BLEND_SHAPE;
    }
}
