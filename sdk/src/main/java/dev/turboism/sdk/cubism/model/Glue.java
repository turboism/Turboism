package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.List;

/** One Cubism Glue relation. */
@CubismEditor(from = "5.0.00")
public interface Glue {

    /** Returns this Glue's stable identity within the model. */
    GlueId id();

    /** Editor display name, or the ID text when no authoring name is available. */
    default String name() {
        return id().value();
    }

    /**
     * Renames this Glue (Inspector {@code name} entry) inside the native Undo
     * envelope. The Inspector requires a non-empty name.
     */
    default void setName(final String name) {
        throw unavailable("Glue name editing");
    }

    /**
     * Renames this Glue's Cubism ID (Inspector {@code id} entry) mirroring the
     * Inspector sequence (id rules, undo envelope, model instance refresh, verify,
     * palette refresh).
     */
    default void setId(final GlueId id) {
        throw unavailable("Glue ID editing");
    }

    /**
     * Returns the Glue intensity in model space {@code [0,1]} (Inspector shows
     * {@code 0..100%}).
     */
    default float intensity() {
        throw unavailable("Glue intensity");
    }

    /**
     * Writes the Glue intensity (Inspector {@code intensity} entry) in model space
     * {@code [0,1]} inside the native Undo envelope.
     */
    default void setIntensity(final float intensity) {
        throw unavailable("Glue intensity editing");
    }

    /**
     * Rebinds the source ArtMesh (Inspector source target) inside the native Undo
     * envelope. The target must be an ArtMesh of the active model.
     */
    default void setDrawableA(final ArtMeshId id) {
        throw unavailable("Glue drawable-A editing");
    }

    /**
     * Rebinds the destination ArtMesh (Inspector destination target) inside the
     * native Undo envelope. The target must be an ArtMesh of the active model.
     */
    default void setDrawableB(final ArtMeshId id) {
        throw unavailable("Glue drawable-B editing");
    }

    /** Returns this Glue's position within the model's glue list. */
    default int index() {
        throw unavailable("Glue index");
    }

    /** Returns the Core drawable index of the source ArtMesh. */
    int drawableA();

    /** Returns the Core drawable index of the destination ArtMesh. */
    int drawableB();

    /** Returns the Core parameter indexes this Glue is bound to. */
    IntSequence parameters();

    /** Returns the identity of the source ArtMesh. */
    default ArtMeshId drawableAId() {
        throw unavailable("Glue drawable A");
    }

    /** Returns the identity of the destination ArtMesh. */
    default ArtMeshId drawableBId() {
        throw unavailable("Glue drawable B");
    }

    /** Returns the identities of the parameters this Glue is bound to. */
    default List<ParameterId> parameterIds() {
        throw unavailable("Glue parameters");
    }

    /** Returns the per-vertex weights on source ArtMesh A, each in {@code [0,1]}. */
    default FloatSequence weightsA() {
        throw unavailable("Glue vertex weights A");
    }

    /** Returns the per-vertex weights on destination ArtMesh B, each in {@code [0,1]}. */
    default FloatSequence weightsB() {
        throw unavailable("Glue vertex weights B");
    }

    /**
     * Replaces the per-vertex weights on source ArtMesh A inside the native Undo envelope.
     *
     * @param weights per-vertex weight values in {@code [0,1]}
     */
    default void setWeightsA(final float[] weights) {
        throw unavailable("Glue vertex-weight A editing");
    }

    /**
     * Replaces the per-vertex weights on destination ArtMesh B inside the native Undo envelope.
     *
     * @param weights per-vertex weight values in {@code [0,1]}
     */
    default void setWeightsB(final float[] weights) {
        throw unavailable("Glue vertex-weight B editing");
    }

    private static UnsupportedOperationException unavailable(final String feature) {
        return new UnsupportedOperationException(feature + " is unavailable.");
    }
}
