package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

/** Deformers in one Cubism model. */
@CubismEditor
public interface Deformers {

    /**
     * Returns every deformer in the model, in host order.
     *
     * @return the all
     */
    List<Deformer> all();

    /**
     * @throws NoSuchElementException when the ID is absent
     *
     * @param id the ID
     * @return the find
     */
    Deformer find(DeformerId id);

    /**
     * Creates a Warp Deformer with {@code name} and {@code rows}×{@code columns} grid under
     * {@code parent} at {@code index} (negative = append; {@code null} parent = model root).
     *
     * <p>The native two-phase flow is used: construct {@code CWarpDeformerSource} → set grid
     * → add to the Deformer source set → attach to the Part tree, all admitted into one native
     * Undo entry.</p>
     *
     * @throws IllegalArgumentException when {@code name} is blank or rows/columns are not positive
     * @param name the name
     * @param parent the parent
     * @param index the index
     * @param rows the rows
     * @param columns the columns
     * @return the resulting {@code WarpDeformer}
     */
    default WarpDeformer createWarp(String name, Part parent, int index, int rows, int columns) {
        throw unavailable("Warp Deformer creation");
    }

    /**
     * Creates a Warp directly with its final grid and target deformer, in one creation edit.
     * The Part tree parent and target deformer are independent. Grid points are already in
     * the target deformer coordinate space (canvas space when the target is empty); this
     * method performs no coordinate conversion. No default grid is published first.
     *
     * @throws NoSuchElementException when the target deformer is absent from this model
     * @param name the name
     * @param parent the parent
     * @param index the index
     * @param target the target
     * @param grid the grid
     * @return the resulting {@code WarpDeformer}
     */
    default WarpDeformer createWarp(
            String name, Part parent, int index, java.util.Optional<DeformerId> target, WarpGrid grid) {
        throw unavailable("Initialized Warp Deformer creation");
    }

    /**
     * Creates a Rotation Deformer with {@code name} under {@code parent} at {@code index}
     * (negative = append; {@code null} parent = model root).
     *
     * @throws IllegalArgumentException when {@code name} is blank
     * @param name the name
     * @param parent the parent
     * @param index the index
     * @return the resulting {@code RotationDeformer}
     */
    default RotationDeformer createRotation(String name, Part parent, int index) {
        throw unavailable("Rotation Deformer creation");
    }

    /**
     * Deletes {@code deformer} through the native selection + native DELETE command path.
     *
     * @param deformer the deformer
     */
    default void remove(Deformer deformer) {
        throw unavailable("Deformer deletion");
    }

    /**
     * Applies {@code deformer} to its child elements through the native command path on the
     * reviewed Editors. The host owns the child-element semantics.
     *
     * @param deformer the deformer
     */
    @CubismEditor(from = "5.0.00")
    default void applyToChildren(Deformer deformer) {
        throw unavailable("Apply deformer to child elements");
    }

    /**
     * Automatically creates the standard Cubism deformer hierarchy and binds the supplied ArtMeshes
     * to their assigned structural slots in one native Undo entry.
     *
     * <p>Requires Cubism Editor 5.1.00 or later. Earlier Editor releases fail closed with
     * {@link UnsupportedOperationException}.
     *
     * @param assignments mapping from ArtMesh IDs to their target auto-deformer slots
     * @return summary of newly created deformers and assigned ArtMeshes
     * @throws IllegalArgumentException when {@code assignments} is null or empty
     * @throws UnsupportedOperationException when the host Editor does not support auto-create deformers
     */
    @CubismEditor(from = "5.1.00")
    default AutoCreateDeformersResult autoCreate(Map<ArtMeshId, AutoDeformerSlot> assignments) {
        throw unavailable("Auto-create deformers");
    }

    /**
     * Validates evaluated parent-child containment across all Warp Deformers in this model without
     * mutating model state, selection, or Undo history.
     *
     * @return read-only containment validation reports, one per Warp Deformer in host order
     */
    @CubismEditor(from = "5.0.00")
    default List<DeformerContainmentReport> validateContainment() {
        throw unavailable("Deformer containment validation");
    }

    private static UnsupportedOperationException unavailable(final String feature) {
        return new UnsupportedOperationException(feature + " is unavailable.");
    }
}
