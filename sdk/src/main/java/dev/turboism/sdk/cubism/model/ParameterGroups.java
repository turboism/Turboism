package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterGroupId;
import java.util.List;
import java.util.NoSuchElementException;

/** Parameter folders in one Editor model. */
@CubismEditor
public interface ParameterGroups {

    /**
     * Returns all groups in stable pre-order, starting with the root group.
     *
     * @return the all
     */
    List<ParameterGroup> all();

    /**
     * Returns the root parameter folder.
     *
     * @return the root
     */
    ParameterGroup root();

    /**
     * @throws NoSuchElementException when the ID is absent
     *
     * @param id the ID
     * @return the find
     */
    ParameterGroup find(ParameterGroupId id);

    /**
     * Creates a new parameter folder under the root folder and returns it.
     *
     * <p>The folder is created with the requested name and a fresh unique ID.
     * The write is undoable and generation-bound.</p>
     *
     * @throws IllegalArgumentException when the name is blank
     * @throws UnsupportedOperationException when the backend does not support parameter-group editing
     * @param name the name
     * @return the add group
     */
    default ParameterGroup addGroup(final String name) {
        java.util.Objects.requireNonNull(name, "name");
        throw new UnsupportedOperationException("ParameterGroup creation is unavailable.");
    }

    /**
     * Deletes one parameter folder and all of its descendant folders and parameters.
     *
     * @throws NoSuchElementException when the folder is absent
     * @throws UnsupportedOperationException when the backend does not support parameter-group editing
     * @param id the ID
     */
    default void removeGroup(final dev.turboism.sdk.cubism.id.ParameterGroupId id) {
        java.util.Objects.requireNonNull(id, "id");
        throw new UnsupportedOperationException("ParameterGroup deletion is unavailable.");
    }

    /**
     * Moves one parameter into the requested folder through the Editor undo path.
     *
     * @throws NoSuchElementException when the parameter or the folder is absent
     * @throws UnsupportedOperationException when the backend does not support parameter-group editing
     * @param parameterId the parameter ID
     * @param targetGroupId the target group ID
     */
    default void moveParameter(
            final dev.turboism.sdk.cubism.id.ParameterId parameterId,
            final dev.turboism.sdk.cubism.id.ParameterGroupId targetGroupId) {
        java.util.Objects.requireNonNull(parameterId, "parameterId");
        java.util.Objects.requireNonNull(targetGroupId, "targetGroupId");
        throw new UnsupportedOperationException("ParameterGroup move is unavailable.");
    }
    /**
     * Moves a parameter to a zero-based position in the target's mixed folder/parameter list,
     * measured after removing the moved parameter. The inclusive upper bound appends.
     * A same-position move is a no-op; negative and oversized indices are rejected before writing.
     *
     * @throws IllegalArgumentException when the index is outside the resulting target list
     * @throws NoSuchElementException when the parameter or folder is absent
     * @throws UnsupportedOperationException when indexed moves are unavailable
     * @param parameterId the parameter ID
     * @param targetGroupId the target group ID
     * @param insertIndex the insert index
     */
    default void moveParameter(
            final dev.turboism.sdk.cubism.id.ParameterId parameterId,
            final ParameterGroupId targetGroupId,
            final int insertIndex) {
        java.util.Objects.requireNonNull(parameterId, "parameterId");
        java.util.Objects.requireNonNull(targetGroupId, "targetGroupId");
        if (insertIndex < 0) throw new IllegalArgumentException("insertIndex must not be negative");
        throw new UnsupportedOperationException("Indexed ParameterGroup move is unavailable.");
    }
}
