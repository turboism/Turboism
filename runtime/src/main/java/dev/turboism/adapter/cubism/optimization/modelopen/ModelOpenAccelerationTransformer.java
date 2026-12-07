package dev.turboism.adapter.cubism.optimization.modelopen;

import dev.turboism.adapter.cubism.optimization.BytecodePatchRouter;
import dev.turboism.adapter.cubism.optimization.psd.PsdOptimizationTransformer;
import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;

/**
 * Coordinates JVMTI classfile transformations that accelerate Cubism model open and texture loading.
 *
 * <p>Registered during agent initialization to patch GL texture uploads, parallel RGBA texture
 * packing, memory-stream PNG decode, zero-copy bounded parallel pre-decoding, redundant setup
 * elision, explicit GC elision, MethodHandle-backed XML deserialization, primitive array
 * deserialization, buffered archive reading, and zero-copy archive reads across Cubism
 * {@code 5.0.00} through {@code 5.3.05}.</p>
 *
 * <p>The dispatch lives in one {@link BytecodePatchRouter} declaration. The declaration states the
 * three facts the former branch chain hid: an exact class name owns its patcher chain, a candidate
 * patcher releases the class when its shape gate declines, and the PSD family is the tail that
 * accepts every remaining class.</p>
 */
public final class ModelOpenAccelerationTransformer implements ClassFileTransformer {

    /**
     * Dispatches one class to its reviewed model-open patchers.
     *
     * <p>Exact routes resolve before the shader package prefix and the candidate chain. The GC
     * elision patcher and the streaming XML deserializer both rewrite {@code UUSerialize}, so their
     * exact route chains them instead of dispatching twice.</p>
     */
    private static final BytecodePatchRouter ROUTER = BytecodePatchRouter.builder()
            .prefix(DirectTextureUploadPatcher.SHADER_PACKAGE_PREFIX, DirectTextureUploadPatcher::tryPatch)
            .exact(ImageDecodePatcher.UT_IMAGE, ImageDecodePatcher::tryPatch)
            .exact(ImageDecodePatcher.IMAGE_RESOURCE, ImageDecodePatcher::tryPatch)
            .exact(ModelOpenFlowPatcher.MODEL_SOURCE_COMPANION, ModelOpenFlowPatcher::tryPatch)
            .exact(ModelVerifyAssertionPatcher.TARGET, ModelVerifyAssertionPatcher::tryPatch)
            .exact(DropCompletePatcher.EVENT_DROP_HELPER, DropCompletePatcher::tryPatch)
            .exact(ModelOpenFlowPatcher.DOCUMENT_LOADER, ModelOpenFlowPatcher::tryPatch)
            .exact(FloatArrayDeserializerPatcher.TARGET_INTERNAL_NAME, FloatArrayDeserializerPatcher::tryPatch)
            .exact(IntArrayDeserializerPatcher.TARGET_INTERNAL_NAME, IntArrayDeserializerPatcher::tryPatch)
            .exact(ArchiveReadPatcher.ARCHIVE_READER, ArchiveReadPatcher::tryPatch)
            .exact(ArchiveReadPatcher.GRAPHICS_READ_LAMBDA, ArchiveReadPatcher::tryPatch)
            .exact(ArchiveReadPatcher.SERIALIZE_READ_LAMBDA, ArchiveReadPatcher::tryPatch)
            .exact(BufferedRandomAccessReadPatcher.TARGET, BufferedRandomAccessReadPatcher::tryPatch)
            .exact(
                    DeserializeGcElisionPatcher.TARGET_INTERNAL_NAME,
                    DeserializeGcElisionPatcher::tryPatch,
                    StreamingXmlDeserializePatcher::tryPatch)
            .exact(DeserializeReflectFastPatcher.PROPERTY_SET_INTERNAL_NAME, DeserializeReflectFastPatcher::tryPatch)
            .exact(
                    DeserializeReflectFastPatcher.CLASS_SERIALIZER_INTERNAL_NAME,
                    DeserializeReflectFastPatcher::tryPatch)
            .candidate(
                    ExtendedInterpolationParallelPatcher::isSupportedTarget,
                    ExtendedInterpolationParallelPatcher::tryPatch)
            .candidate(ParameterPaletteCoalescePatcher::isSupportedTarget, ParameterPaletteCoalescePatcher::tryPatch)
            .candidate(DeserializeGcElisionPatcher::isCandidateTarget, DeserializeGcElisionPatcher::tryPatch)
            .claim(SaxBuilderFastPatcher::isCandidateTarget, SaxBuilderFastPatcher::tryPatch)
            .otherwise((internalName, loader, classfileBuffer) ->
                    PsdOptimizationTransformer.tryTransform(loader, internalName, classfileBuffer))
            .build();

    /**
     * Constructs the model-open acceleration transformer for agent registration.
     */
    public ModelOpenAccelerationTransformer() {}

    @Override
    public byte[] transform(
            final ClassLoader loader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] classfileBuffer) {
        return ROUTER.route(className, loader, classfileBuffer);
    }
}
