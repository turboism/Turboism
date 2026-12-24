package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterGroupId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.ui.appearance.model.ParameterGroupAppearance;
import java.util.List;
import java.util.Optional;

/** One folder in the Editor parameter hierarchy. */
@CubismEditor
public interface ParameterGroup {

    /**
     * Returns this folder's stable identity.
     *
     * @return the ID
     */
    ParameterGroupId id();

    /**
     * Returns this ParameterGroup's Cubism parameter-palette UI projection.
     *
     * @return the UI
     */
    default ParameterGroupAppearance ui() {
        return ParameterGroupAppearance.unavailable();
    }

    /**
     * Returns the folder's display name, or empty when it has none.
     *
     * @return an optional name
     */
    Optional<String> name();

    /**
     * Returns the parent folder identity, or empty for the root folder.
     *
     * @return an optional parent ID
     */
    Optional<ParameterGroupId> parentId();

    /**
     * Returns the identities of this folder's direct child folders, in order.
     *
     * @return the child group IDs
     */
    List<ParameterGroupId> childGroupIds();

    /**
     * Returns the identities of the parameters filed directly in this folder, in order.
     *
     * @return the parameter IDs
     */
    List<ParameterId> parameterIds();

    /**
     * Returns direct folders and parameters in their actual mixed native order.
     * Separate child-group and parameter lists cannot reconstruct this order.
     *
     * @throws UnsupportedOperationException when the backend cannot read the mixed order
     * @return the ordered children
     */
    default List<ParameterGroupChild> orderedChildren() {
        throw unavailable("ParameterGroup mixed order");
    }

    /**
     * Renames this folder through the Editor undo path.
     *
     * @throws IllegalArgumentException when the name is blank
     * @param name the name
     */
    default void rename(final String name) {
        throw unavailable("ParameterGroup renaming");
    }

    private static UnsupportedOperationException unavailable(final String feature) {
        return new UnsupportedOperationException(feature + " is unavailable.");
    }
}
