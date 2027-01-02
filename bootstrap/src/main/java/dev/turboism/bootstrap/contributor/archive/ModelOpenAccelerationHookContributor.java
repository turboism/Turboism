package dev.turboism.bootstrap.contributor.archive;

import dev.turboism.adapter.cubism.OptimizationTransformers;
import dev.turboism.bootstrap.policy.AbstractAccelerationHookContributor;
import dev.turboism.config.optimization.OptimizationCatalog;
import java.lang.instrument.ClassFileTransformer;

/** Installs model-open acceleration before Cubism loads document and image classes. */
public final class ModelOpenAccelerationHookContributor extends AbstractAccelerationHookContributor {

    /** Startup policy kill-switch identifier for model-open acceleration. */
    public static final String HOOK_POLICY_ID = "cubism.model.open-acceleration";

    private static final String ID = "TURBOISM_MODEL_OPEN_ACCELERATION";

    /** Creates the model-open acceleration hook contributor. */
    public ModelOpenAccelerationHookContributor() {
        super(ID, HOOK_POLICY_ID, OptimizationCatalog.MODEL_OPEN_ACCELERATION);
    }

    @Override
    protected ClassFileTransformer createTransformer() {
        return OptimizationTransformers.createModelOpenAccelerationTransformer();
    }
}
