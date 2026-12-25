package dev.turboism.bootstrap;

import dev.turboism.adapter.cubism.optimization.CompositeTargetedClassFileTransformer;
import dev.turboism.adapter.cubism.optimization.modelopen.ModelOpenAccelerationTransformer;
import dev.turboism.adapter.cubism.optimization.psd.PsdOptimizationTransformer;
import dev.turboism.config.optimization.OptimizationCatalog;
import java.lang.instrument.ClassFileTransformer;

/** Installs model-open acceleration before Cubism loads document and image classes. */
final class ModelOpenAccelerationHookContributor extends AbstractAccelerationHookContributor {

    static final String HOOK_POLICY_ID = "cubism.model.open-acceleration";
    private static final String ID = "TURBOISM_MODEL_OPEN_ACCELERATION";

    ModelOpenAccelerationHookContributor() {
        super(ID, HOOK_POLICY_ID, OptimizationCatalog.MODEL_OPEN_ACCELERATION);
    }

    @Override
    protected ClassFileTransformer createTransformer() {
        return CompositeTargetedClassFileTransformer.of(
                new ModelOpenAccelerationTransformer(), new PsdOptimizationTransformer());
    }
}
