package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ArtMeshId;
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
     * Creates a new custom ArtPath brush preset in this model's brush catalog
     * ({@code CArtPathBrushSetting}) inside the native Undo envelope.
     *
     * @param spec brush configuration; {@link ArtPathBrushSpec#name()} must be present
     * @return newly created brush preset projection including its generated GUID
     * @throws IllegalArgumentException when {@code spec} is missing a name or has invalid fields
     * @throws UnsupportedOperationException when custom brush creation is unavailable on this host
     */
    @CubismEditor(from = "5.0.00")
    default ArtPathBrushPreset createBrush(final ArtPathBrushSpec spec) {
        throw new UnsupportedOperationException("ArtPath custom brush creation is unavailable.");
    }

    /**
     * Updates an existing ArtPath brush preset identified by {@code brushGuid} inside the native
     * Undo envelope.
     *
     * @param brushGuid non-blank native {@code CArtPathBrushGuid} of the target brush
     * @param spec sparse brush configuration updates
     * @return updated brush preset projection read back from the host
     * @throws NoSuchElementException when no brush matches {@code brushGuid}
     * @throws IllegalArgumentException when {@code brushGuid} or {@code spec} is invalid
     * @throws UnsupportedOperationException when custom brush editing is unavailable on this host
     */
    @CubismEditor(from = "5.0.00")
    default ArtPathBrushPreset updateBrush(final String brushGuid, final ArtPathBrushSpec spec) {
        throw new UnsupportedOperationException("ArtPath custom brush editing is unavailable.");
    }

    /**
     * Removes an unused ArtPath brush preset identified by {@code brushGuid} from this model's
     * brush catalog inside the native Undo envelope.
     *
     * <p>Implementations reject removal when any ArtPath in the model still references
     * {@code brushGuid} so no dangling brush references are created.</p>
     *
     * @param brushGuid non-blank native {@code CArtPathBrushGuid} of the brush to remove
     * @throws NoSuchElementException when no brush matches {@code brushGuid}
     * @throws IllegalStateException when one or more ArtPaths currently reference {@code brushGuid}
     * @throws UnsupportedOperationException when custom brush deletion is unavailable on this host
     */
    @CubismEditor(from = "5.0.00")
    default void removeBrush(final String brushGuid) {
        throw new UnsupportedOperationException("ArtPath custom brush deletion is unavailable.");
    }

    /**
     * Reads the Editor's active ArtPath default brush setting ({@code CArtPathDefaultBrushSetting}).
     *
     * @return immutable snapshot of the active default brush setting
     * @throws UnsupportedOperationException when default brush setting access is unavailable on this host
     */
    @CubismEditor(from = "5.0.00")
    default ArtPathDefaultBrushSetting defaultBrushSetting() {
        throw new UnsupportedOperationException("ArtPath default brush setting read is unavailable.");
    }

    /**
     * Updates the Editor's active ArtPath default brush setting ({@code CArtPathDefaultBrushSetting})
     * inside the native Undo envelope.
     *
     * @param setting replacement default brush setting
     * @return updated default brush setting read back from the host
     * @throws UnsupportedOperationException when default brush setting updates are unavailable on this host
     */
    @CubismEditor(from = "5.0.00")
    default ArtPathDefaultBrushSetting setDefaultBrushSetting(final ArtPathDefaultBrushSetting setting) {
        throw new UnsupportedOperationException("ArtPath default brush setting write is unavailable.");
    }

    /**
     * Performs headless read-only line-width and line-center sampling against an ArtMesh texture
     * using {@code ArtMeshHandler} and {@code LineInfoPickParam}.
     *
     * @param artMeshId target ArtMesh identifier
     * @param startPoint start coordinate of the sampling segment
     * @param endPoint end coordinate of the sampling segment
     * @param param line-info picking parameters
     * @return sampled line width and line center coordinates
     * @throws NoSuchElementException when the target ArtMesh is absent
     * @throws IllegalStateException when no active modeling view context is available
     * @throws UnsupportedOperationException when headless line-info picking is unavailable on this host
     */
    @CubismEditor(from = "5.0.00")
    default ArtPathLineInfoPickResult pickLineInfo(
            final ArtMeshId artMeshId,
            final Point2 startPoint,
            final Point2 endPoint,
            final ArtPathLineInfoPickParam param) {
        throw new UnsupportedOperationException("ArtPath headless line-info picking is unavailable.");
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
