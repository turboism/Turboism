package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;

/**
 * Scales the currently selected ArtMeshes by explicit horizontal and vertical factors without
 * opening a dialog.
 *
 * @param scaleX positive finite horizontal scale factor
 * @param scaleY positive finite vertical scale factor
 */
@CubismEditor
public record EditorResizeArtMeshWithScaleRequest(double scaleX, double scaleY) implements EditorParameterizedRequest {

    /**
     * Validates that both scale factors are finite and strictly positive.
     *
     * @param scaleX positive finite horizontal scale factor
     * @param scaleY positive finite vertical scale factor
     */
    public EditorResizeArtMeshWithScaleRequest {
        if (!Double.isFinite(scaleX) || scaleX <= 0.0) {
            throw new IllegalArgumentException("scaleX must be finite and > 0");
        }
        if (!Double.isFinite(scaleY) || scaleY <= 0.0) {
            throw new IllegalArgumentException("scaleY must be finite and > 0");
        }
    }

    /**
     * @return the parameterized command this request drives: resize ArtMesh with scale
     */
    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.RESIZE_ARTMESH_WITH_SCALE;
    }
}
