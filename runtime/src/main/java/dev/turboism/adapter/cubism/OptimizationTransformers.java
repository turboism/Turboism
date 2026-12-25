package dev.turboism.adapter.cubism;

import dev.turboism.adapter.cubism.optimization.atlas.AtlasParallelPatcher;
import dev.turboism.adapter.cubism.optimization.export.RuntimeExportAccelerationTransformer;
import dev.turboism.adapter.cubism.optimization.modelopen.ModelOpenAccelerationTransformer;
import dev.turboism.adapter.cubism.optimization.psd.PsdOptimizationTransformer;
import dev.turboism.adapter.cubism.optimization.save.SaveOptimizationPatchRoutes;
import java.util.List;

/**
 * Composes sibling optimization patchers into composite {@link java.lang.instrument.ClassFileTransformer}
 * instances at the {@code adapter.cubism} layer, keeping optimization feature sub-packages mutually
 * isolated.
 */
public final class OptimizationTransformers {

    private OptimizationTransformers() {}

    /**
     * Creates the full runtime-export transformer composing export, save, and atlas patch routes.
     *
     * @return composite runtime-export acceleration transformer
     */
    public static RuntimeExportAccelerationTransformer createRuntimeExportAccelerationTransformer() {
        return new RuntimeExportAccelerationTransformer(
                List.of(SaveOptimizationPatchRoutes::registerRoutes, AtlasParallelPatcher::registerRoutes));
    }

    /**
     * Creates the full model-open transformer composing model-open routes with the PSD fallback
     * transformer.
     *
     * @return composite model-open acceleration transformer
     */
    public static ModelOpenAccelerationTransformer createModelOpenAccelerationTransformer() {
        return new ModelOpenAccelerationTransformer(
                PsdOptimizationTransformer.ALL_TARGETS,
                (internalName, loader, classfileBuffer) ->
                        PsdOptimizationTransformer.tryTransform(loader, internalName, classfileBuffer));
    }
}
