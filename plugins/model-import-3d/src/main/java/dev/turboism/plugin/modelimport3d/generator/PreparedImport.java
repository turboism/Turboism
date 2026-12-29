package dev.turboism.plugin.modelimport3d.generator;

import dev.turboism.plugin.modelimport3d.model.ModelImportContracts.OptimizationSummary;
import dev.turboism.plugin.modelimport3d.viewer.ViewerScene;

public record PreparedImport(
        SurfaceImport.Prepared simple,
        SurfaceWarpLayerAuthoring.Prepared layered,
        SurfaceVertexAuthoring.Prepared vertices,
        OptimizationSummary optimization,
        NativeModelImport.Prepared character,
        ViewerScene previewScene) {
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

    public PreparedImport(
            SurfaceImport.Prepared simple,
            SurfaceWarpLayerAuthoring.Prepared layered,
            SurfaceVertexAuthoring.Prepared vertices,
            OptimizationSummary optimization) {
        this(simple, layered, vertices, optimization, null);
    }

    public PreparedImport(
            SurfaceImport.Prepared simple,
            SurfaceWarpLayerAuthoring.Prepared layered,
            SurfaceVertexAuthoring.Prepared vertices) {
        this(simple, layered, vertices, null);
    }

    public PreparedImport(SurfaceImport.Prepared simple, SurfaceWarpLayerAuthoring.Prepared layered) {
        this(simple, layered, null);
    }

    public PreparedImport {
        if ((simple == null ? 0 : 1)
                        + (layered == null ? 0 : 1)
                        + (vertices == null ? 0 : 1)
                        + (character == null ? 0 : 1)
                != 1) throw new IllegalArgumentException("one import plan required");
    }
}
