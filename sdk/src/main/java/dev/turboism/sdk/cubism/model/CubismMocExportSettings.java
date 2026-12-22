package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;
import java.util.Optional;

/**
 * Explicit settings for official MOC3 export; origin and scale use canvas pixels.
 *
 * <p>When {@link #targetFormat()} is empty, the runtime exporter selects the host Editor's highest
 * supported MOC3 format ({@link CubismMocFormat#V5_03_00} on Cubism {@code 5.3.00+} and
 * {@link CubismMocFormat#V5_00_00} on Cubism {@code 5.0.00}–{@code 5.2.03}).</p>
 */
@CubismEditor
public record CubismMocExportSettings(
        float originX,
        float originY,
        float pixelsPerUnit,
        boolean includeInvisibleParts,
        boolean includeSketchParts,
        boolean includeInvisibleMeshes,
        boolean includeInvisibleAliases,
        boolean extendEdgeColors,
        boolean includeArtMeshDisplayInfo,
        Optional<CubismMocFormat> targetFormat,
        boolean includeModelJson,
        boolean includePhysicsJson,
        boolean includePoseJson) {
    /** Creates export settings with the original MOC3 and texture output using the host's highest format. */
    public CubismMocExportSettings(
            final float originX,
            final float originY,
            final float pixelsPerUnit,
            final boolean includeInvisibleParts,
            final boolean includeSketchParts,
            final boolean includeInvisibleMeshes,
            final boolean includeInvisibleAliases,
            final boolean extendEdgeColors) {
        this(
                originX,
                originY,
                pixelsPerUnit,
                includeInvisibleParts,
                includeSketchParts,
                includeInvisibleMeshes,
                includeInvisibleAliases,
                extendEdgeColors,
                false,
                Optional.empty(),
                false,
                false,
                false);
    }

    /** Creates export settings with optional ArtMesh display information using the host's highest format. */
    public CubismMocExportSettings(
            final float originX,
            final float originY,
            final float pixelsPerUnit,
            final boolean includeInvisibleParts,
            final boolean includeSketchParts,
            final boolean includeInvisibleMeshes,
            final boolean includeInvisibleAliases,
            final boolean extendEdgeColors,
            final boolean includeArtMeshDisplayInfo) {
        this(
                originX,
                originY,
                pixelsPerUnit,
                includeInvisibleParts,
                includeSketchParts,
                includeInvisibleMeshes,
                includeInvisibleAliases,
                extendEdgeColors,
                includeArtMeshDisplayInfo,
                Optional.empty(),
                false,
                false,
                false);
    }

    public CubismMocExportSettings {
        Objects.requireNonNull(targetFormat, "targetFormat");
        if (!Float.isFinite(originX)
                || !Float.isFinite(originY)
                || !Float.isFinite(pixelsPerUnit)
                || pixelsPerUnit <= 0) {
            throw new IllegalArgumentException("Export origin must be finite and pixelsPerUnit positive and finite.");
        }
    }
}
