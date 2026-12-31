package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Target export layout type for official Cubism Editor MOC3 export.
 *
 * <p>Corresponds to Cubism Editor's native {@code CMocExportType} option.</p>
 */
@CubismEditor
public enum CubismMocExportType {
    /** Standard Live2D Cubism SDK export layout ({@code <name>.<size>/texture_NN.png}). */
    SDK,
    /**
     * nizima marketplace dual-resolution three-bundle export ({@code export.zip}, {@code preview.zip},
     * and {@code original.zip} containing the saved {@code .cmo3} source file), using
     * {@code textures/texture_NN.png} layout with configurable {@code nizimaModelName} and
     * {@code nizimaPreviewTextureScale}.
     */
    NIZIMA
}
