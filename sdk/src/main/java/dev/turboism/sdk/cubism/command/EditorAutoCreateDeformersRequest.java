package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.AutoDeformerSlot;
import java.util.Map;
import java.util.Objects;

/**
 * Automatically creates a deformer hierarchy for the active model without opening a dialog
 * (supported on Cubism Editor 5.1.00 and later).
 *
 * @param rootDeformerName non-blank name for the generated root deformer
 * @param includeHiddenObjects whether to include hidden objects when grouping deformers
 * @param slotAssignments optional explicit ArtMesh-to-slot assignments for native
 *     {@code autoDeformerCreate}; when empty, assignments are derived from the filtered ArtMesh selection
 */
@CubismEditor
public record EditorAutoCreateDeformersRequest(
        String rootDeformerName,
        boolean includeHiddenObjects,
        @CubismEditor(from = "5.1.00") Map<ArtMeshId, AutoDeformerSlot> slotAssignments)
        implements EditorParameterizedRequest {

    /**
     * Validates that the root deformer name is non-blank and copies any explicit slot assignments.
     *
     * @param rootDeformerName non-blank name for the generated root deformer
     * @param includeHiddenObjects whether to include hidden objects when grouping deformers
     * @param slotAssignments optional explicit ArtMesh-to-slot assignments (may be {@code null} or empty)
     */
    public EditorAutoCreateDeformersRequest {
        Objects.requireNonNull(rootDeformerName, "rootDeformerName");
        rootDeformerName = rootDeformerName.trim();
        if (rootDeformerName.isEmpty()) {
            throw new IllegalArgumentException("rootDeformerName must not be blank");
        }
        slotAssignments = slotAssignments == null ? Map.of() : Map.copyOf(slotAssignments);
    }

    /**
     * Creates a request that derives ArtMesh slot assignments from the active modeling selection.
     *
     * @param rootDeformerName non-blank name for the generated root deformer
     * @param includeHiddenObjects whether to include hidden objects when grouping deformers
     */
    public EditorAutoCreateDeformersRequest(final String rootDeformerName, final boolean includeHiddenObjects) {
        this(rootDeformerName, includeHiddenObjects, Map.of());
    }

    /**
     * @return the parameterized command this request drives: auto-create deformers
     */
    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.AUTO_CREATE_DEFORMERS;
    }
}
