package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * One Cubism native Auto-Mesh preset entry ({@code MeshGeneratePreset$Setting}).
 *
 * @param name display name of the preset
 * @param options typed {@code MeshGenerateSetting} parameters captured by the preset
 * @param builtIn {@code true} for Cubism's built-in default presets, {@code false} for user-saved presets
 */
@CubismEditor(from = "5.0.00")
public record AutoMeshPreset(String name, NativeAutoMeshOptions options, boolean builtIn) {

    /**
     * Validates the preset name and options.
     *
     * @param name non-blank preset display name
     * @param options non-null native auto-mesh options
     * @param builtIn whether this entry is a built-in Cubism default preset
     */
    public AutoMeshPreset {
        Objects.requireNonNull(name, "name");
        if (name.isBlank()) {
            throw new IllegalArgumentException("AutoMeshPreset name must not be blank");
        }
        Objects.requireNonNull(options, "options");
    }
}
