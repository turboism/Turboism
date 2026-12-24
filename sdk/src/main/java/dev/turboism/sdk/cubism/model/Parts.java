package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.NoSuchElementException;

/** Parts in one Cubism model. */
@CubismEditor
public interface Parts {

    /**
     * Returns every Part in the model, in host order.
     *
     * @return the all
     */
    List<Part> all();

    /**
     * Creates a Part with {@code name} and appends it under the model root.
     *
     * <p>The native two-phase flow is used: construct {@code CPartSource} → add to the Part source
     * set → attach to the Part tree, all admitted into one native Undo entry.</p>
     *
     * @param name the name
     * @return the resulting {@code Part}
     */
    default Part create(String name) {
        return create(name, null, -1);
    }

    /**
     * Creates a Part with {@code name} under {@code parent} at {@code index} (negative = append;
     * {@code null} parent = model root).
     *
     * @throws IllegalArgumentException when {@code name} is blank
     * @param name the name
     * @param parent the parent
     * @param index the index
     * @return the resulting {@code Part}
     */
    default Part create(String name, Part parent, int index) {
        throw unavailable("Part creation");
    }

    /**
     * Appends sibling Parts in input order under one existing parent (null means root).
     * The batch is one authoring edit; no intermediate instance state is published.
     * Duplicate names are allowed and receive distinct generated IDs.
     *
     * @throws IllegalArgumentException when any name is blank
     * @param names the names
     * @param parent the parent
     * @return the create many
     */
    default List<Part> createMany(List<String> names, Part parent) {
        throw unavailable("Batch Part creation");
    }

    /**
     * Deletes {@code part} through the native selection + native DELETE command path.
     *
     * @param part the part
     */
    default void remove(Part part) {
        throw unavailable("Part deletion");
    }

    private static UnsupportedOperationException unavailable(final String feature) {
        return new UnsupportedOperationException(feature + " is unavailable.");
    }

    /**
     * @throws NoSuchElementException when the ID is absent
     *
     * @param id the ID
     * @return the find
     */
    Part find(PartId id);

    /**
     * Creates a new Part under the root Part and returns it.
     *
     * <p>The Part is created with the requested ID as its display name and the
     * Editor default draw order. The write is undoable and generation-bound.</p>
     *
     * @throws IllegalArgumentException when the ID is blank or already present
     * @param id the ID
     * @return the add
     */
    default Part add(final String id) {
        return add(new PartId(id));
    }

    /**
     * Creates a new Part under the root Part and returns it.
     *
     * @throws IllegalArgumentException when the ID is blank or already present
     * @param id the ID
     * @return the add
     */
    default Part add(final PartId id) {
        java.util.Objects.requireNonNull(id, "id");
        throw unavailable("Part creation");
    }

    /**
     * Creates a new Part under the requested parent Part and returns it.
     *
     * @throws IllegalArgumentException when the ID is blank or already present
     * @throws NoSuchElementException when the parent Part is absent
     * @param id the ID
     * @param parentId the parent ID
     * @return the add
     */
    default Part add(final String id, final PartId parentId) {
        return add(new PartId(id), parentId);
    }

    /**
     * Creates a new Part under the requested parent Part and returns it.
     *
     * @throws IllegalArgumentException when the ID is blank or already present
     * @throws NoSuchElementException when the parent Part is absent
     * @param id the ID
     * @param parentId the parent ID
     * @return the add
     */
    default Part add(final PartId id, final PartId parentId) {
        java.util.Objects.requireNonNull(id, "id");
        java.util.Objects.requireNonNull(parentId, "parentId");
        throw unavailable("Part creation");
    }

    /**
     * Duplicates one Part (including its subtree) next to the source Part and returns the copy.
     *
     * @throws NoSuchElementException when the source Part is absent
     * @param id the ID
     * @return the copy
     */
    default Part copy(final PartId id) {
        java.util.Objects.requireNonNull(id, "id");
        throw unavailable("Part duplication");
    }

    /**
     * Deletes one Part and its entire subtree.
     *
     * @throws NoSuchElementException when the Part is absent
     * @param id the ID
     */
    default void remove(final PartId id) {
        java.util.Objects.requireNonNull(id, "id");
        throw unavailable("Part deletion");
    }
}
