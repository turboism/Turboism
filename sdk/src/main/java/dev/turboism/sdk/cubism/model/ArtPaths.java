package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import java.util.List;
import java.util.NoSuchElementException;

/**
 * ArtPath objects in one Cubism model (Wave 2 fail-closed interface).
 *
 * <p>Runtime adapters activate only when verified cross-version bytecode selector records for
 * {@code CArtPathSource} are present; otherwise every operation fails closed with
 * {@link UnsupportedOperationException}.</p>
 */
@CubismEditor(from = "5.0.00")
public interface ArtPaths {

    /** Returns whether the running host exposes verified ArtPath selectors. */
    default boolean supported() {
        return false;
    }

    /** Returns every ArtPath in the model, in host order. */
    default List<ArtPath> all() {
        throw new UnsupportedOperationException("Cubism ArtPath access is unavailable on this host.");
    }

    /** @throws NoSuchElementException when the ID is absent */
    default ArtPath find(final ModelObjectId id) {
        throw new UnsupportedOperationException("Cubism ArtPath access is unavailable on this host.");
    }

    /** Creates a new ArtPath inside the native Undo envelope. */
    default ArtPath create(final String name, final List<Point2> controlPoints) {
        throw new UnsupportedOperationException("Cubism ArtPath creation is unavailable on this host.");
    }

    /** Deletes the ArtPath identified by {@code id} inside the native Undo envelope. */
    default void remove(final ModelObjectId id) {
        throw new UnsupportedOperationException("Cubism ArtPath deletion is unavailable on this host.");
    }
}
