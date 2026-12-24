package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;

/** Glue relations in one Cubism model. */
@CubismEditor(from = "5.0.00")
public interface Glues {

    /**
     * Returns every glue relation in the model, in host order.
     *
     * @return the all
     */
    List<Glue> all();

    /**
     * @throws NoSuchElementException when the ID is absent
     *
     * @param id the ID
     * @return the find
     */
    Glue find(GlueId id);

    /**
     * Creates a new Glue relation binding {@code drawableA} and {@code drawableB} inside the
     * native Undo envelope.
     *
     * @param name display name of the new Glue relation
     * @param drawableA first target ArtMesh identifier
     * @param drawableB second target ArtMesh identifier
     * @return handle to the newly created Glue relation
     * @throws IllegalArgumentException when {@code name} is blank or {@code drawableA} equals
     *     {@code drawableB}
     * @throws NoSuchElementException when either target ArtMesh is absent
     * @throws UnsupportedOperationException when Glue creation is unavailable on this host
     */
    default Glue create(final String name, final ArtMeshId drawableA, final ArtMeshId drawableB) {
        throw new UnsupportedOperationException("Glue creation is unavailable.");
    }

    /**
     * Creates a new Glue relation binding {@code drawableA} and {@code drawableB} with initial
     * vertex-pair bindings and per-vertex A/B weights inside the native Undo envelope.
     *
     * @param name display name of the new Glue relation
     * @param drawableA first target ArtMesh identifier
     * @param drawableB second target ArtMesh identifier
     * @param vertexBindings initial bound vertex pairs and per-vertex A/B weights
     * @return handle to the newly created Glue relation
     * @throws IllegalArgumentException when {@code name} is blank, {@code drawableA} equals
     *     {@code drawableB}, or any vertex binding is out of bounds or duplicated
     * @throws NoSuchElementException when either target ArtMesh is absent
     * @throws UnsupportedOperationException when Glue creation or vertex-binding authoring is
     *     unavailable on this host
     */
    default Glue create(
            final String name,
            final ArtMeshId drawableA,
            final ArtMeshId drawableB,
            final List<GlueVertexBinding> vertexBindings) {
        throw new UnsupportedOperationException("Glue creation is unavailable.");
    }

    /**
     * Deletes {@code glue} from the model inside the native Undo envelope.
     *
     * @throws UnsupportedOperationException when Glue deletion is unavailable on this host
     * @param glue the glue
     */
    default void remove(final Glue glue) {
        throw new UnsupportedOperationException("Glue deletion is unavailable.");
    }

    /**
     * Deletes the Glue identified by {@code id} from the model inside the native Undo envelope.
     *
     * @throws NoSuchElementException when the ID is absent
     * @throws UnsupportedOperationException when Glue deletion is unavailable on this host
     * @param id the ID
     */
    default void remove(final GlueId id) {
        throw new UnsupportedOperationException("Glue deletion is unavailable.");
    }

    /**
     * Returns the exact Cubism Editor version of the verified Glue provider.
     *
     * <p>Core-only or otherwise unversioned providers return empty. Callers must compare the
     * returned text by exact equality; this is not a version range.</p>
     *
     * @return exact active Editor version, or empty when no versioned Editor provider is bound
     */
    default Optional<String> providerVersion() {
        return Optional.empty();
    }
}
