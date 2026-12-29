package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;

/**
 * Scales the currently selected modeling objects (ArtMeshes, ArtPaths, WarpDeformers, and
 * RotationDeformers) by explicit horizontal and vertical factors without opening a dialog.
 *
 * <p>Backward-compatible 2-argument construction defaults {@code currentKeyformOnly} to
 * {@code false}, scaling every keyform of each selected object. When {@code currentKeyformOnly}
 * is {@code true}, only the current keyform of each selected object is scaled, and all selected
 * objects must currently lie on a keyform. RotationDeformers maintain a single scalar scale and
 * require uniform scaling ({@code scaleX == scaleY}).</p>
 *
 * @param scaleX positive finite horizontal scale factor
 * @param scaleY positive finite vertical scale factor
 * @param currentKeyformOnly whether to scale only the current keyform instead of all keyforms
 */
@CubismEditor
public record EditorResizeArtMeshWithScaleRequest(double scaleX, double scaleY, boolean currentKeyformOnly)
        implements EditorParameterizedRequest {

    /**
     * Validates that both scale factors are finite and strictly positive.
     *
     * @param scaleX positive finite horizontal scale factor
     * @param scaleY positive finite vertical scale factor
     * @param currentKeyformOnly whether to scale only the current keyform instead of all keyforms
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
     * Creates a request that scales all keyforms of the selected modeling objects
     * ({@code currentKeyformOnly = false}).
     *
     * @param scaleX positive finite horizontal scale factor
     * @param scaleY positive finite vertical scale factor
     */
    public EditorResizeArtMeshWithScaleRequest(final double scaleX, final double scaleY) {
        this(scaleX, scaleY, false);
    }

    /**
     * @return the parameterized command this request drives: resize ArtMesh with scale
     */
    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.RESIZE_ARTMESH_WITH_SCALE;
    }
}
