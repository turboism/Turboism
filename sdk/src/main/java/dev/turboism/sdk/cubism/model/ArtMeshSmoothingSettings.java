package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;

/**
 * Immutable smoothing / subdivision settings for an ArtMesh ({@code CSubdivisionExtension}).
 *
 * @param enabled whether smooth subdivision is enabled on the ArtMesh
 * @param divisions subdivision division count (must be {@code >= 1})
 * @param useEdgeRefine whether edge refinement is enabled during subdivision
 */
@CubismEditor(from = "5.0.00")
public record ArtMeshSmoothingSettings(boolean enabled, int divisions, boolean useEdgeRefine) {

    /** Cubism's default subdivision division count when {@code CSubdivisionExtension} is created. */
    public static final int DEFAULT_DIVISIONS = 2;

    /** Maximum accepted subdivision division count. */
    public static final int MAX_DIVISIONS = 16;

    /**
     * Validates smoothing settings.
     *
     * @param enabled whether smooth subdivision is enabled
     * @param divisions subdivision division count in {@code [1, 16]}
     * @param useEdgeRefine whether edge refinement is enabled
     */
    public ArtMeshSmoothingSettings {
        if (divisions < 1 || divisions > MAX_DIVISIONS) {
            throw new IllegalArgumentException("divisions must be in [1, " + MAX_DIVISIONS + "], got " + divisions);
        }
    }

    /**
     * Returns the default disabled smoothing state ({@code enabled = false},
     * {@code divisions = 2}, {@code useEdgeRefine = false}).
     *
     * @return disabled smoothing settings
     */
    public static ArtMeshSmoothingSettings disabled() {
        return new ArtMeshSmoothingSettings(false, DEFAULT_DIVISIONS, false);
    }
}
