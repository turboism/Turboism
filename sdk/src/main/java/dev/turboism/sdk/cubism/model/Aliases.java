package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;

/** Model Alias objects in one Cubism 5.3+ model. */
@CubismEditor(from = "5.3.00")
public interface Aliases {

    /**
     * Returns every Alias in the model, in host order.
     *
     * @return immutable list of Aliases in host order
     */
    List<Alias> all();

    /**
     * Finds the Alias with the given identifier.
     *
     * @param id Alias identifier to look up
     * @return matching Alias
     * @throws NoSuchElementException when the ID is absent
     */
    Alias find(AliasId id);

    /**
     * Creates a new Alias at the model root referencing {@code referenceObject} inside the native
     * Undo envelope.
     *
     * @param name non-empty display name for the new Alias
     * @param referenceObject referenced Part, ArtMesh, or Deformer
     * @return newly created Alias
     * @throws IllegalArgumentException when {@code name} is blank or {@code referenceObject} is invalid or circular
     * @throws UnsupportedOperationException when Alias creation is unavailable on this host
     */
    default Alias create(final String name, final ModelObjectReference referenceObject) {
        return create(name, Optional.empty(), referenceObject);
    }

    /**
     * Creates a new Alias under an optional parent Part referencing {@code referenceObject} inside
     * the native Undo envelope.
     *
     * @param name non-empty display name for the new Alias
     * @param parentPartId destination parent Part ID, or empty for the model root
     * @param referenceObject referenced Part, ArtMesh, or Deformer
     * @return newly created Alias
     * @throws IllegalArgumentException when {@code name} is blank or {@code referenceObject} is invalid or circular
     * @throws UnsupportedOperationException when Alias creation is unavailable on this host
     */
    default Alias create(
            final String name, final Optional<PartId> parentPartId, final ModelObjectReference referenceObject) {
        throw new UnsupportedOperationException("Alias creation is unavailable.");
    }

    /**
     * Deletes {@code alias} from the model inside the native Undo envelope.
     *
     * @param alias Alias to delete
     * @throws UnsupportedOperationException when Alias deletion is unavailable on this host
     */
    default void remove(final Alias alias) {
        throw new UnsupportedOperationException("Alias deletion is unavailable.");
    }

    /**
     * Deletes the Alias identified by {@code id} from the model inside the native Undo envelope.
     *
     * @param id identifier of the Alias to delete
     * @throws NoSuchElementException when the ID is absent
     * @throws UnsupportedOperationException when Alias deletion is unavailable on this host
     */
    default void remove(final AliasId id) {
        throw new UnsupportedOperationException("Alias deletion is unavailable.");
    }

    /**
     * Returns the exact Cubism Editor version of the verified Alias provider.
     *
     * @return exact active Editor version, or empty when no versioned Editor provider is bound
     */
    default Optional<String> providerVersion() {
        return Optional.empty();
    }
}
