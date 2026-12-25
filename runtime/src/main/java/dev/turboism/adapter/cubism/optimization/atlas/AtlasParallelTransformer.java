package dev.turboism.adapter.cubism.optimization.atlas;

import dev.turboism.adapter.cubism.optimization.BytecodePatchRouter;
import dev.turboism.adapter.cubism.optimization.ModuleClassFileTransformer;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import java.security.ProtectionDomain;
import java.util.Set;

/**
 * Coordinates JVMTI classfile transformations that parallelize multi-page texture atlas rebuilds
 * and atlas-input prewarming.
 */
public final class AtlasParallelTransformer implements ModuleClassFileTransformer, TargetedClassFileTransformer {

    private static final BytecodePatchRouter ROUTER = BytecodePatchRouter.builder()
            .exact(
                    AtlasParallelPatcher.TARGET,
                    (internalName, loader, classfileBuffer) ->
                            AtlasParallelPatcher.patch(internalName, classfileBuffer))
            .exact(
                    AtlasParallelPatcher.TEXTURE_MANAGER_TARGET,
                    (internalName, loader, classfileBuffer) ->
                            AtlasParallelPatcher.patch(internalName, classfileBuffer))
            .build();

    private static final Set<String> TARGET_INTERNAL_NAMES = Set.copyOf(ROUTER.exactInternalNames());

    /** Constructs the atlas parallelization transformer. */
    public AtlasParallelTransformer() {}

    @Override
    public Set<String> targetInternalNames() {
        return TARGET_INTERNAL_NAMES;
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader loader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] classfileBuffer) {
        return ROUTER.route(className, loader, classfileBuffer);
    }
}
