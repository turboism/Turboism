package dev.turboism.adapter.cubism.optimization.save;

import dev.turboism.adapter.cubism.optimization.BytecodePatchRouter;
import dev.turboism.adapter.cubism.optimization.ModuleClassFileTransformer;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import java.security.ProtectionDomain;
import java.util.Set;

/**
 * Coordinates JVMTI classfile transformations accelerating Cubism model save and image write paths.
 */
public final class SaveAccelerationTransformer implements ModuleClassFileTransformer, TargetedClassFileTransformer {

    private static final BytecodePatchRouter ROUTER = BytecodePatchRouter.builder()
            .exact(BufferedRandomAccessPatcher.TARGET, BufferedRandomAccessPatcher::tryPatch)
            .exact(UtImagePngPatcher.TARGET, UtImagePngPatcher::tryPatch)
            .exact(StreamingXmlArchivePatcher.TARGET, StreamingXmlArchivePatcher::tryPatch)
            .exact(PrimitiveArraySerializerPatcher.FLOAT_SERIALIZER, PrimitiveArraySerializerPatcher::tryPatch)
            .exact(PrimitiveArraySerializerPatcher.INT_SERIALIZER, PrimitiveArraySerializerPatcher::tryPatch)
            .build();

    private static final Set<String> TARGET_INTERNAL_NAMES = Set.copyOf(ROUTER.exactInternalNames());

    /** Constructs the save acceleration transformer. */
    public SaveAccelerationTransformer() {}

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
