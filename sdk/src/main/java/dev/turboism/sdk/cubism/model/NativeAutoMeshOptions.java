package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.Locale;
import java.util.Objects;

/**
 * Typed configuration for Cubism's native texture-contour Auto-Mesh generator
 * ({@code MeshGenerateSetting}).
 *
 * @param outerDensity outer contour vertex spacing (must be {@code >= 1})
 * @param innerDensity inner grid vertex spacing (must be {@code >= 0})
 * @param margin outer contour expansion margin in pixels (must be {@code >= 0})
 * @param innerMargin inner margin offset in pixels (must be {@code >= 0})
 * @param minMargin minimum contour margin in pixels (must be {@code >= 0})
 * @param densityScale global density multiplier (must be finite and {@code > 0})
 * @param minBoundsPt minimum polygon vertex count for small contours (must be {@code >= 0})
 * @param thresholdAlpha alpha threshold in {@code [0, 255]} for opaque contour detection
 */
@CubismEditor(from = "5.0.00")
public record NativeAutoMeshOptions(
        int outerDensity,
        int innerDensity,
        int margin,
        int innerMargin,
        int minMargin,
        float densityScale,
        int minBoundsPt,
        int thresholdAlpha) {

    /**
     * Validates all eight native auto-mesh generation parameters.
     *
     * @param outerDensity perimeter vertex spacing
     * @param innerDensity interior vertex spacing
     * @param margin outer contour margin
     * @param innerMargin inner contour margin
     * @param minMargin minimum contour margin
     * @param densityScale global density multiplier
     * @param minBoundsPt minimum bounding polygon vertex count
     * @param thresholdAlpha alpha cutoff in {@code [0, 255]}
     */
    public NativeAutoMeshOptions {
        if (outerDensity < 1) {
            throw new IllegalArgumentException("outerDensity must be >= 1, got " + outerDensity);
        }
        if (innerDensity < 0) {
            throw new IllegalArgumentException("innerDensity must be >= 0, got " + innerDensity);
        }
        if (margin < 0) {
            throw new IllegalArgumentException("margin must be >= 0, got " + margin);
        }
        if (innerMargin < 0) {
            throw new IllegalArgumentException("innerMargin must be >= 0, got " + innerMargin);
        }
        if (minMargin < 0) {
            throw new IllegalArgumentException("minMargin must be >= 0, got " + minMargin);
        }
        ModelContracts.requireFinite(densityScale, "densityScale");
        if (densityScale <= 0.0f) {
            throw new IllegalArgumentException("densityScale must be > 0, got " + densityScale);
        }
        if (minBoundsPt < 0) {
            throw new IllegalArgumentException("minBoundsPt must be >= 0, got " + minBoundsPt);
        }
        if (thresholdAlpha < 0 || thresholdAlpha > 255) {
            throw new IllegalArgumentException("thresholdAlpha must be in [0, 255], got " + thresholdAlpha);
        }
    }

    /**
     * Returns the {@code "light"} native auto-mesh preset.
     *
     * @return light preset options
     */
    public static NativeAutoMeshOptions light() {
        return new NativeAutoMeshOptions(80, 80, 14, 14, 5, 1.0f, 15, 0);
    }

    /**
     * Returns the {@code "standard"} native auto-mesh preset.
     *
     * @return standard preset options
     */
    public static NativeAutoMeshOptions standard() {
        return new NativeAutoMeshOptions(50, 50, 14, 14, 5, 1.0f, 10, 0);
    }

    /**
     * Returns the {@code "heavy"} native auto-mesh preset.
     *
     * @return heavy preset options
     */
    public static NativeAutoMeshOptions heavy() {
        return new NativeAutoMeshOptions(25, 25, 3, 2, 2, 1.0f, 5, 0);
    }

    /**
     * Returns the {@code "deformation"} native auto-mesh preset with finer outer/inner
     * density and tighter margin suited for smooth mesh deformation.
     *
     * @return deformation preset options
     */
    public static NativeAutoMeshOptions deformation() {
        return new NativeAutoMeshOptions(15, 15, 2, 2, 2, 1.0f, 4, 0);
    }

    /**
     * Resolves a named preset ({@code "light"}, {@code "standard"}, {@code "heavy"}, or
     * {@code "deformation"}) into its typed {@link NativeAutoMeshOptions}.
     *
     * @param preset preset name (case-insensitive)
     * @return typed options for the preset
     * @throws IllegalArgumentException when {@code preset} is blank or unknown
     */
    public static NativeAutoMeshOptions forPreset(final String preset) {
        final String normalized =
                Objects.requireNonNull(preset, "preset").trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "light" -> light();
            case "standard" -> standard();
            case "heavy" -> heavy();
            case "deformation" -> deformation();
            default ->
                throw new IllegalArgumentException(
                        "Unknown auto-mesh preset '" + preset + "' (expected light, standard, heavy, or deformation)");
        };
    }
}
