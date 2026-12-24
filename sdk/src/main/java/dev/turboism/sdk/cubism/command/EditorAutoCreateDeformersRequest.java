package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Automatically creates a deformer hierarchy for the active model without opening a dialog
 * (supported on Cubism Editor 5.1.00 and later).
 *
 * @param rootDeformerName non-blank name for the generated root deformer
 * @param includeHiddenObjects whether to include hidden objects when grouping deformers
 */
@CubismEditor
public record EditorAutoCreateDeformersRequest(String rootDeformerName, boolean includeHiddenObjects)
        implements EditorParameterizedRequest {

    /**
     * Validates that the root deformer name is non-blank.
     *
     * @param rootDeformerName non-blank name for the generated root deformer
     * @param includeHiddenObjects whether to include hidden objects when grouping deformers
     */
    public EditorAutoCreateDeformersRequest {
        Objects.requireNonNull(rootDeformerName, "rootDeformerName");
        rootDeformerName = rootDeformerName.trim();
        if (rootDeformerName.isEmpty()) {
            throw new IllegalArgumentException("rootDeformerName must not be blank");
        }
    }

    /**
     * @return the parameterized command this request drives: auto-create deformers
     */
    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.AUTO_CREATE_DEFORMERS;
    }
}
