package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.List;

/** One Cubism Glue relation. */
@CubismEditor(from = "5.0.00")
public interface Glue {

    /**
     * Returns this Glue's stable identity within the model.
     *
     * @return the ID
     */
    GlueId id();

    /**
     * Editor display name, or the ID text when no authoring name is available.
     *
     * @return the name
     */
    default String name() {
        return id().value();
    }

    /**
     * Renames this Glue (Inspector {@code name} entry) inside the native Undo
     * envelope. The Inspector requires a non-empty name.
     *
     * @param name the name
     */
    default void setName(final String name) {
        throw unavailable("Glue name editing");
    }

    /**
     * Renames this Glue's Cubism ID (Inspector {@code id} entry) mirroring the
     * Inspector sequence (id rules, undo envelope, model instance refresh, verify,
     * palette refresh).
     *
     * @param id the ID
     */
    default void setId(final GlueId id) {
        throw unavailable("Glue ID editing");
    }

    /**
     * Returns the Glue intensity in model space {@code [0,1]} (Inspector shows
     * {@code 0..100%}).
     *
     * @return the intensity
     */
    default float intensity() {
        throw unavailable("Glue intensity");
    }

    /**
     * Writes the Glue intensity (Inspector {@code intensity} entry) in model space
     * {@code [0,1]} inside the native Undo envelope.
     *
     * @param intensity the intensity
     */
    default void setIntensity(final float intensity) {
        throw unavailable("Glue intensity editing");
    }

    /**
     * Rebinds the source ArtMesh (Inspector source target) inside the native Undo
     * envelope. The target must be an ArtMesh of the active model.
     *
     * @param id the ID
     */
    default void setDrawableA(final ArtMeshId id) {
        throw unavailable("Glue drawable-A editing");
    }

    /**
     * Rebinds the destination ArtMesh (Inspector destination target) inside the
     * native Undo envelope. The target must be an ArtMesh of the active model.
     *
     * @param id the ID
     */
    default void setDrawableB(final ArtMeshId id) {
        throw unavailable("Glue drawable-B editing");
    }

    /**
     * Returns this Glue's position within the model's glue list.
     *
     * @return the index
     */
    default int index() {
        throw unavailable("Glue index");
    }

    /**
     * Returns the Core drawable index of the source ArtMesh.
     *
     * @return the drawable a
     */
    int drawableA();

    /**
     * Returns the Core drawable index of the destination ArtMesh.
     *
     * @return the drawable b
     */
    int drawableB();

    /**
     * Returns the Core parameter indexes this Glue is bound to.
     *
     * @return the parameters
     */
    IntSequence parameters();

    /**
     * Returns the identity of the source ArtMesh.
     *
     * @return the drawable a ID
     */
    default ArtMeshId drawableAId() {
        throw unavailable("Glue drawable A");
    }

    /**
     * Returns the identity of the destination ArtMesh.
     *
     * @return the drawable b ID
     */
    default ArtMeshId drawableBId() {
        throw unavailable("Glue drawable B");
    }

    /**
     * Returns the identities of the parameters this Glue is bound to.
     *
     * @return the parameter IDs
     */
    default List<ParameterId> parameterIds() {
        throw unavailable("Glue parameters");
    }

    /**
     * Returns the bound vertex pairs and their per-vertex A/B weights for this Glue seam,
     * in host order.
     *
     * @return immutable list of bound vertex pairs and per-vertex A/B weights
     */
    default List<GlueVertexBinding> vertexBindings() {
        throw unavailable("Glue vertex bindings");
    }

    /**
     * Replaces this Glue's bound vertex pairs and per-vertex A/B weights inside the native Undo
     * envelope. Vertex indices must refer to valid vertices on {@code drawableA} and
     * {@code drawableB}, with no duplicate pairs and finite {@code [0, 1]} weights.
     *
     * @param bindings ordered vertex-pair bindings and A/B weights to store
     */
    default void setVertexBindings(final List<GlueVertexBinding> bindings) {
        throw unavailable("Glue vertex binding editing");
    }

    /**
     * Returns this Glue's generation-bound Editor authoring parameter bindings in stable host order.
     *
     * @return immutable list of parameter bindings targeting this Glue
     */
    default List<ParameterBinding> getParameterBindings() {
        throw unavailable("Glue parameter binding projection");
    }

    /**
     * Observes stored ordinary keyform writer prerequisites without probing setters or starting
     * a transaction.
     *
     * @return read-only observation of stored ordinary keyform writer prerequisites
     */
    default OrdinaryKeyformWriteSupport ordinaryKeyformWriteSupport() {
        return OrdinaryKeyformWriteSupport.unknown();
    }

    /**
     * Reads detached stored Glue forms, bound parameter axes, grid rows, and vertex bindings
     * together without moving Editor sliders.
     *
     * @return detached stored authoring snapshot
     * @throws UnsupportedOperationException when exact-version stored authoring reads are unavailable
     */
    @CubismEditor(from = "5.0.00")
    default GlueAuthoringSnapshot authoringSnapshot() {
        throw unavailable("Glue stored authoring snapshot");
    }

    /**
     * Locates one existing ordinary Glue keyform by its complete parameter-GUID tuple.
     * Coordinate order is irrelevant; omitted, duplicate, and undeclared keys are rejected.
     * No keys are created and no sliders are moved.
     *
     * @param coordinates every bound ordinary parameter's GUID and exact key value
     * @return generation-bound stored-form reference, not an evaluated form
     * @throws IllegalArgumentException for invalid or ambiguous coordinates/layout
     * @throws java.util.NoSuchElementException when the existing tuple is missing
     * @throws UnsupportedOperationException when exact-version keyform access is unavailable
     */
    @CubismEditor(from = "5.0.00")
    default GlueKeyform ordinaryKeyform(final List<GlueAuthoringSnapshot.Coordinate> coordinates) {
        throw unavailable("Glue ordinary keyform");
    }

    /**
     * Writes sparse stored intensities for a bounded batch of existing independent,
     * non-default ordinary Glue forms in one native Undo contribution.
     *
     * @param expected detached state read from this Glue before planning the edits
     * @param edits bounded list of sparse non-default ordinary keyform value edits
     * @throws IllegalStateException when the expected state or owning generation is stale
     * @throws IllegalArgumentException for invalid, duplicate, shared, or mismatched targets
     * @throws UnsupportedOperationException for default forms or unavailable verified authoring
     */
    @CubismEditor(from = "5.0.00")
    default void setOrdinaryKeyformValues(final GlueAuthoringSnapshot expected, final List<GlueKeyformValues> edits) {
        throw unavailable("Glue ordinary keyform values batch");
    }

    private static UnsupportedOperationException unavailable(final String feature) {
        return new UnsupportedOperationException(feature + " is unavailable.");
    }
}
