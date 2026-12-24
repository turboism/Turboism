package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;

/**
 * Sets the draw order across all keyforms of every ArtMesh in the active model without opening a
 * dialog (supported on Cubism Editor 5.2.03 and later).
 *
 * @param drawOrder target draw order in {@code [0, 1000]}
 */
@CubismEditor
public record EditorChangeAllMeshDrawOrderRequest(int drawOrder) implements EditorParameterizedRequest {

    /**
     * Validates that the draw order is within {@code [0, 1000]}.
     *
     * @param drawOrder target draw order in {@code [0, 1000]}
     */
    public EditorChangeAllMeshDrawOrderRequest {
        if (drawOrder < 0 || drawOrder > 1000) {
            throw new IllegalArgumentException("drawOrder must be within [0, 1000]");
        }
    }

    /**
     * @return the parameterized command this request drives: change all mesh draw order
     */
    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.CHANGE_ALL_MESH_DRAW_ORDER;
    }
}
