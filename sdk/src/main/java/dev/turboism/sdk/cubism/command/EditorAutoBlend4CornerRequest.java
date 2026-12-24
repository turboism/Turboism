package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;

/**
 * Synthesizes 4-corner keyform blends for the currently selected modeling objects without opening
 * a dialog.
 *
 * @param blendMesh whether to blend ArtMesh vertex shapes
 * @param blendDeformer whether to blend deformer shapes
 * @param blendOpacity whether to blend opacity values
 * @param blendDrawOrder whether to blend draw-order values
 */
@CubismEditor
public record EditorAutoBlend4CornerRequest(
        boolean blendMesh, boolean blendDeformer, boolean blendOpacity, boolean blendDrawOrder)
        implements EditorParameterizedRequest {

    /**
     * Validates that at least one blend target is enabled.
     *
     * @param blendMesh whether to blend ArtMesh vertex shapes
     * @param blendDeformer whether to blend deformer shapes
     * @param blendOpacity whether to blend opacity values
     * @param blendDrawOrder whether to blend draw-order values
     */
    public EditorAutoBlend4CornerRequest {
        if (!blendMesh && !blendDeformer && !blendOpacity && !blendDrawOrder) {
            throw new IllegalArgumentException("at least one blend option must be true");
        }
    }

    /**
     * @return the parameterized command this request drives: synthesize 4 corners
     */
    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.AUTO_BLEND_4_CORNER;
    }
}
