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

    /**
     * Performs a read-only preflight inspection of an authorized {@code .cmp3} part package
     * without mutating the model or displaying any modal dialog.
     *
     * @param readGrant active {@code READ} user-file grant pointing to a {@code .cmp3} archive
     * @return preflight metadata summary of the part package
     */
    @CubismEditor(from = "5.0.00")
    default PartPackageSummary inspectPackage(final dev.turboism.sdk.ui.UserFileHandle readGrant) {
        java.util.Objects.requireNonNull(readGrant, "readGrant");
        throw unavailable("Part package inspection");
    }

    /**
     * Exports the requested Parts from this model into an authorized {@code .cmp3} file without
     * modal dialogs.
     *
     * @param writeGrant active {@code WRITE} user-file grant for the target {@code .cmp3} file
     * @param overwritePolicy overwrite policy applied if the destination file already exists
     * @param options typed export options specifying the Part IDs and subtree inclusion
     * @return command execution result
     */
    @CubismEditor(from = "5.0.00")
    default dev.turboism.sdk.cubism.command.EditorCommandResult exportPackage(
            final dev.turboism.sdk.ui.UserFileHandle writeGrant,
            final dev.turboism.sdk.cubism.command.EditorOverwritePolicy overwritePolicy,
            final dev.turboism.sdk.cubism.command.EditorModelPartPackageExportOptions options) {
        java.util.Objects.requireNonNull(writeGrant, "writeGrant");
        java.util.Objects.requireNonNull(overwritePolicy, "overwritePolicy");
        java.util.Objects.requireNonNull(options, "options");
        throw unavailable("Part package export");
    }

    /**
     * Imports an authorized {@code .cmp3} part package into this model inside a single native
     * Undo group without modal dialogs.
     *
     * @param readGrant active {@code READ} user-file grant for the source {@code .cmp3} file
     * @param options typed import options specifying optional parent Part and conflict policy
     * @return command execution result
     */
    @CubismEditor(from = "5.0.00")
    default dev.turboism.sdk.cubism.command.EditorCommandResult importPackage(
            final dev.turboism.sdk.ui.UserFileHandle readGrant,
            final dev.turboism.sdk.cubism.command.EditorModelPartPackageImportOptions options) {
        java.util.Objects.requireNonNull(readGrant, "readGrant");
        java.util.Objects.requireNonNull(options, "options");
        throw unavailable("Part package import");
    }
}
