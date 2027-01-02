package dev.turboism.bootstrap.contributor.export;

import dev.turboism.adapter.cubism.OptimizationTransformers;
import dev.turboism.bootstrap.policy.AbstractAccelerationHookContributor;
import dev.turboism.config.optimization.OptimizationCatalog;
import java.lang.instrument.ClassFileTransformer;

/** Installs runtime export acceleration before Cubism loads exporter and archive classes. */
public final class RuntimeExportAccelerationHookContributor extends AbstractAccelerationHookContributor {

    /** Startup policy kill-switch identifier for runtime export acceleration. */
    public static final String HOOK_POLICY_ID = "cubism.model.runtime-export-acceleration";

    private static final String ID = "TURBOISM_RUNTIME_EXPORT_ACCELERATION";

    /** Creates the runtime export acceleration hook contributor. */
    public RuntimeExportAccelerationHookContributor() {
        super(ID, HOOK_POLICY_ID, OptimizationCatalog.RUNTIME_EXPORT_ACCELERATION);
    }

    @Override
    protected ClassFileTransformer createTransformer() {
        return OptimizationTransformers.createRuntimeExportAccelerationTransformer();
    }
}
