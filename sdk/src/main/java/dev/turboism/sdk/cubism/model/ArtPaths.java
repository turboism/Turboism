package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ArtPathId;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;

/** ArtPath objects in one Cubism 5 model. */
@CubismEditor(from = "5.0.00")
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
     * Creates a new ArtPath at the model root inside the native Undo envelope.
     *
     * @param name non-empty display name for the new ArtPath
     * @param geometry initial control points and curve/brush settings
     * @return newly created ArtPath
     * @throws UnsupportedOperationException when ArtPath creation is unavailable on this host
     */
    default ArtPath create(final String name, final ArtPathGeometry geometry) {
        return create(name, Optional.empty(), geometry);
    }

    /**
     * Creates a new ArtPath under an optional Part or Deformer parent inside the native Undo envelope.
     *
     * @param name non-empty display name for the new ArtPath
     * @param parent destination Part or Deformer parent, or empty for the model root
     * @param geometry initial control points and curve/brush settings
     * @return newly created ArtPath
     * @throws UnsupportedOperationException when ArtPath creation is unavailable on this host
     */
    default ArtPath create(
            final String name, final Optional<ModelObjectReference> parent, final ArtPathGeometry geometry) {
        throw new UnsupportedOperationException("ArtPath creation is unavailable.");
    }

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
     * Returns every verified Cubism 5.0+ ArtPath brush preset registered in this model's brush
     * catalog ({@code CArtPathBrushSetting}), in host order.
     *
     * @return immutable list of brush presets with non-empty GUIDs and display names
     * @throws UnsupportedOperationException when verified brush catalog discovery is unavailable on this host
     */
    @CubismEditor(from = "5.0.00")
    default List<ArtPathBrushPreset> brushes() {
        throw new UnsupportedOperationException("ArtPath brush catalog is unavailable.");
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
