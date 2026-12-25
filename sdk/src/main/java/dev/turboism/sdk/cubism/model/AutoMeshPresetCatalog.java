package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;

/**
 * Read/apply catalog for Cubism Editor's native Auto-Mesh presets ({@code MeshGeneratePreset}).
 *
 * <p>Exposes both Cubism's built-in default presets (large, medium, and small object) and any
 * user-saved presets persisted in Cubism's native preset store, and applies a selected preset's
 * parameters to a target {@link Drawable} in one undoable Editor transaction.</p>
 */
@CubismEditor(from = "5.0.00")
public interface AutoMeshPresetCatalog {

    /**
     * Returns all available native Auto-Mesh presets (built-in defaults followed by user-saved
     * presets).
     *
     * @return immutable list of presets
     */
    List<AutoMeshPreset> presets();

    /**
     * Returns Cubism's built-in default Auto-Mesh presets.
     *
     * @return immutable list of built-in presets
     */
    List<AutoMeshPreset> defaultPresets();

    /**
     * Returns user-saved Auto-Mesh presets loaded from Cubism's native preset store.
     *
     * @return immutable list of user presets
     */
    List<AutoMeshPreset> userPresets();

    /**
     * Looks up a preset by exact name (case-sensitive first, then case-insensitive fallback).
     *
     * @param name preset name to search for
     * @return matching preset if present
     */
    default Optional<AutoMeshPreset> find(final String name) {
        Objects.requireNonNull(name, "name");
        final List<AutoMeshPreset> all = presets();
        for (AutoMeshPreset preset : all) {
            if (preset.name().equals(name)) {
                return Optional.of(preset);
            }
        }
        for (AutoMeshPreset preset : all) {
            if (preset.name().equalsIgnoreCase(name)) {
                return Optional.of(preset);
            }
        }
        return Optional.empty();
    }

    /**
     * Applies the named preset's {@link NativeAutoMeshOptions} to {@code drawable}'s persisted
     * {@code MeshGenerateSetting} without triggering {@code updateMesh}.
     *
     * @param drawable target ArtMesh drawable
     * @param presetName name of the preset to apply
     * @throws NoSuchElementException when no preset matches {@code presetName}
     */
    default void applyTo(final Drawable drawable, final String presetName) {
        Objects.requireNonNull(drawable, "drawable");
        Objects.requireNonNull(presetName, "presetName");
        final AutoMeshPreset preset = find(presetName)
                .orElseThrow(() -> new NoSuchElementException("Unknown Auto-Mesh preset: " + presetName));
        drawable.setStoredAutoMeshOptions(preset.options());
    }
}
