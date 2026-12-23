package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ArtPathId;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;

/** ArtPath objects in one Cubism 5 model. */
@CubismEditor(from = "5.1.00")
public interface ArtPaths {

    /**
     * Returns every ArtPath in the model, in host order.
     *
     * @return immutable list of ArtPaths in host order
     */
    List<ArtPath> all();

    /**
     * Finds the ArtPath with the given identifier.
     *
     * @param id ArtPath identifier to look up
     * @return matching ArtPath
     * @throws NoSuchElementException when the ID is absent
     */
    ArtPath find(ArtPathId id);

    /**
     * Deletes {@code artPath} from the model inside the native Undo envelope.
     *
     * @param artPath ArtPath to delete
     * @throws UnsupportedOperationException when ArtPath deletion is unavailable on this host
     */
    default void remove(final ArtPath artPath) {
        throw new UnsupportedOperationException("ArtPath deletion is unavailable.");
    }

    /**
     * Deletes the ArtPath identified by {@code id} from the model inside the native Undo envelope.
     *
     * @param id identifier of the ArtPath to delete
     * @throws NoSuchElementException when the ID is absent
     * @throws UnsupportedOperationException when ArtPath deletion is unavailable on this host
     */
    default void remove(final ArtPathId id) {
        throw new UnsupportedOperationException("ArtPath deletion is unavailable.");
    }

    /**
     * Returns the exact Cubism Editor version of the verified ArtPath provider.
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
