package dev.turboism.plugin.modelimport3d.generator;

import dev.turboism.plugin.modelimport3d.model.ModelImportContracts.OptimizationSummary;
import dev.turboism.plugin.modelimport3d.viewer.ViewerScene;

/** PreparedImport for 3D model import. */
public record PreparedImport(
        SurfaceImport.Prepared simple,
        SurfaceWarpLayerAuthoring.Prepared layered,
        SurfaceVertexAuthoring.Prepared vertices,
        OptimizationSummary optimization,
        NativeModelImport.Prepared character,
        ViewerScene previewScene) {
    /**
     * Creates a new {@code PreparedImport} instance.
     *
     * @param simple the simple
     * @param layered the layered
     * @param vertices the vertices
     * @param optimization the optimization
     * @param character the character
     */
    public PreparedImport(
            SurfaceImport.Prepared simple,
            SurfaceWarpLayerAuthoring.Prepared layered,
            SurfaceVertexAuthoring.Prepared vertices,
            OptimizationSummary optimization,
            NativeModelImport.Prepared character) {
        this(
                simple,
                layered,
                vertices,
                optimization,
                character,
                character == null ? null : character.materials().scene());
    }

    /**
     * Creates a new {@code PreparedImport} instance.
     *
     * @param simple the simple
     * @param layered the layered
     * @param vertices the vertices
     * @param optimization the optimization
     */
    public PreparedImport(
            SurfaceImport.Prepared simple,
            SurfaceWarpLayerAuthoring.Prepared layered,
            SurfaceVertexAuthoring.Prepared vertices,
            OptimizationSummary optimization) {
        this(simple, layered, vertices, optimization, null);
    }

    /**
     * Creates a new {@code PreparedImport} instance.
     *
     * @param simple the simple
     * @param layered the layered
     * @param vertices the vertices
     */
    public PreparedImport(
            SurfaceImport.Prepared simple,
            SurfaceWarpLayerAuthoring.Prepared layered,
            SurfaceVertexAuthoring.Prepared vertices) {
        this(simple, layered, vertices, null);
    }

    /**
     * Creates a new {@code PreparedImport} instance.
     *
     * @param simple the simple
     * @param layered the layered
     */
    public PreparedImport(SurfaceImport.Prepared simple, SurfaceWarpLayerAuthoring.Prepared layered) {
        this(simple, layered, null);
    }

    /**
     * Creates a new {@code PreparedImport} instance.
     *
     * @param simple the simple
     * @param layered the layered
     * @param vertices the vertices
     * @param optimization the optimization
     * @param character the character
     * @param previewScene the preview scene
     */
    public PreparedImport {
        if ((simple == null ? 0 : 1)
                        + (layered == null ? 0 : 1)
                        + (vertices == null ? 0 : 1)
                        + (character == null ? 0 : 1)
                != 1) throw new IllegalArgumentException("one import plan required");
    }
}
