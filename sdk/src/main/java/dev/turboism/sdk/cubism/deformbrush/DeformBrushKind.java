package dev.turboism.sdk.cubism.deformbrush;

import dev.turboism.sdk.CubismEditor;

/**
 * Identifies one of Cubism Editor's four native deformation brush setting models.
 */
@CubismEditor(from = "5.0.00")
public enum DeformBrushKind {

    /**
     * Modeling deformation brush ({@code DeformBrushSetting}, available from Cubism 5.0.00).
     */
    DEFORM,

    /**
     * Reshape warp deformer brush ({@code ReshapeWarpDeformerBrushSetting}, available from Cubism 5.0.00).
     */
    RESHAPE_WARP_DEFORMER,

    /**
     * Expansion/shrink deformation brush ({@code ExpansionBrushSetting}, available from Cubism 5.3.00).
     */
    EXPANSION,

    /**
     * Mesh editor deformation brush ({@code MeshEditorDeformBrushSetting}, available from Cubism 5.3.04).
     */
    MESH_EDITOR_DEFORM
}
