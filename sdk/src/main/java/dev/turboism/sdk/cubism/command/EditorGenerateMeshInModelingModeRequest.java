package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;

/**
 * Regenerates meshes for the selected ArtMeshes in modeling mode using explicit mesh-generation
 * settings without opening a dialog.
 *
 * @param outerDensity outer polygon density (must be &gt; 0)
 * @param innerDensity inner polygon density (must be &gt; 0)
 * @param margin outer polygon margin in pixels (must be &gt;= 0)
 */
@CubismEditor
public record EditorGenerateMeshInModelingModeRequest(int outerDensity, int innerDensity, int margin)
        implements EditorParameterizedRequest {

    /**
     * Validates that density and margin parameters are within valid bounds.
     *
     * @param outerDensity outer polygon density (must be &gt; 0)
     * @param innerDensity inner polygon density (must be &gt; 0)
     * @param margin outer polygon margin in pixels (must be &gt;= 0)
     */
    public EditorGenerateMeshInModelingModeRequest {
        if (outerDensity <= 0) {
            throw new IllegalArgumentException("outerDensity must be > 0");
        }
        if (innerDensity <= 0) {
            throw new IllegalArgumentException("innerDensity must be > 0");
        }
        if (margin < 0) {
            throw new IllegalArgumentException("margin must be >= 0");
        }
    }

    /**
     * @return the parameterized command this request drives: generate mesh in modeling mode
     */
    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.GENERATE_MESH_IN_MODELING_MODE;
    }
}
