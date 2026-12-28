package dev.turboism.sdk.cubism.textureatlas;

import dev.turboism.sdk.CubismEditor;

/**
 * Classification of an ArtMesh's effective texel density relative to a reference density.
 *
 * <p>Using the default balance thresholds ({@code 0.5x} and {@code 2.0x} of the reference density):
 * densities below {@code 0.5x} are {@link #UNDER_SAMPLED}, densities above {@code 2.0x} are
 * {@link #OVER_SAMPLED}, and densities within {@code [0.5x, 2.0x]} are {@link #BALANCED}.</p>
 */
@CubismEditor(from = "5.0.00")
public enum TexelDensityStatus {
    /** Effective texel density is below the lower balance threshold (risk of blurry rendering). */
    UNDER_SAMPLED,
    /** Effective texel density is within the balanced target range. */
    BALANCED,
    /** Effective texel density exceeds the upper balance threshold (risk of atlas space waste). */
    OVER_SAMPLED
}
