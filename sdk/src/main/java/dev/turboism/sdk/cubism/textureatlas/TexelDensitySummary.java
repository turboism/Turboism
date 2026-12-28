package dev.turboism.sdk.cubism.textureatlas;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * Aggregated texel density distribution and top imbalanced outliers across evaluated ArtMeshes.
 *
 * @param referenceDensity positive reference density in texels per canvas unit used to compute heat and status
 * @param evaluatedCount number of ArtMeshes with valid non-degenerate geometry included in this summary
 * @param min minimum effective texels per canvas unit ({@code 0.0} when {@code evaluatedCount == 0})
 * @param median median effective texels per canvas unit ({@code 0.0} when {@code evaluatedCount == 0})
 * @param max maximum effective texels per canvas unit ({@code 0.0} when {@code evaluatedCount == 0})
 * @param underSampledCount count of evaluated meshes classified as {@link TexelDensityStatus#UNDER_SAMPLED}
 * @param balancedCount count of evaluated meshes classified as {@link TexelDensityStatus#BALANCED}
 * @param overSampledCount count of evaluated meshes classified as {@link TexelDensityStatus#OVER_SAMPLED}
 * @param outliers bounded list of imbalanced ({@code status != BALANCED}) entries sorted by log2 deviation descending
 * @param entries immutable list of all evaluated per-ArtMesh density entries
 */
@CubismEditor(from = "5.0.00")
public record TexelDensitySummary(
        double referenceDensity,
        int evaluatedCount,
        double min,
        double median,
        double max,
        int underSampledCount,
        int balancedCount,
        int overSampledCount,
        List<ArtMeshTexelDensity> outliers,
        List<ArtMeshTexelDensity> entries) {

    /**
     * Validates and constructs a {@code TexelDensitySummary} record.
     *
     * @param referenceDensity reference density in texels per canvas unit
     * @param evaluatedCount total evaluated ArtMesh count
     * @param min minimum effective texels per canvas unit
     * @param median median effective texels per canvas unit
     * @param max maximum effective texels per canvas unit
     * @param underSampledCount count of under-sampled ArtMeshes
     * @param balancedCount count of balanced ArtMeshes
     * @param overSampledCount count of over-sampled ArtMeshes
     * @param outliers top imbalanced entries sorted by deviation descending
     * @param entries all evaluated entries
     */
    public TexelDensitySummary {
        if (!Double.isFinite(referenceDensity) || referenceDensity <= 0.0) {
            throw new IllegalArgumentException("referenceDensity must be finite and positive");
        }
        if (evaluatedCount < 0 || underSampledCount < 0 || balancedCount < 0 || overSampledCount < 0) {
            throw new IllegalArgumentException("counts must not be negative");
        }
        if (!Double.isFinite(min)
                || min < 0.0
                || !Double.isFinite(median)
                || median < 0.0
                || !Double.isFinite(max)
                || max < 0.0) {
            throw new IllegalArgumentException("density statistics must be finite and non-negative");
        }
        outliers = List.copyOf(Objects.requireNonNull(outliers, "outliers"));
        entries = List.copyOf(Objects.requireNonNull(entries, "entries"));
    }

    /**
     * Returns an empty summary with the given reference density.
     *
     * @param referenceDensity positive reference density
     * @return an empty summary
     */
    public static TexelDensitySummary empty(final double referenceDensity) {
        return new TexelDensitySummary(referenceDensity, 0, 0.0, 0.0, 0.0, 0, 0, 0, List.of(), List.of());
    }
}
