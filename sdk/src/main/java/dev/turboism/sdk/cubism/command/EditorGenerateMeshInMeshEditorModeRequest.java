package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;

/**
 * Regenerates meshes for the selected ArtMeshes in mesh-editor mode using explicit mesh-generation
 * settings without opening a dialog.
 *
 * @param outerDensity outer polygon density (must be &gt; 0)
 * @param innerDensity inner polygon density (must be &gt; 0)
 * @param margin outer polygon margin in pixels (must be &gt;= 0)
 */
@CubismEditor
public record EditorGenerateMeshInMeshEditorModeRequest(int outerDensity, int innerDensity, int margin)
        implements EditorParameterizedRequest {

    /**
     * Validates that density and margin parameters are within valid bounds.
     *
     * @param outerDensity outer polygon density (must be &gt; 0)
     * @param innerDensity inner polygon density (must be &gt; 0)
     * @param margin outer polygon margin in pixels (must be &gt;= 0)
     */
    public EditorGenerateMeshInMeshEditorModeRequest {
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
     * @return the parameterized command this request drives: generate mesh in mesh-editor mode
     */
    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.GENERATE_MESH_IN_MESH_EDITOR_MODE;
    }
}
