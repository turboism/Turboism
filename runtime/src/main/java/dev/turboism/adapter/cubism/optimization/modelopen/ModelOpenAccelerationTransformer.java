package dev.turboism.adapter.cubism.optimization.modelopen;

import dev.turboism.adapter.cubism.optimization.BytecodePatchRouter;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import java.security.ProtectionDomain;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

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
 * patcher releases the class when its shape gate declines, and an optional tail route accepts
 * every remaining class.</p>
 */
public final class ModelOpenAccelerationTransformer implements TargetedClassFileTransformer {

    private static final BytecodePatchRouter DEFAULT_ROUTER = buildRouter(null);
    private static final Set<String> DEFAULT_TARGET_INTERNAL_NAMES = buildTargetInternalNames(DEFAULT_ROUTER, Set.of());
    private static final Set<String> TARGET_PACKAGE_PREFIXES = buildTargetPackagePrefixes(DEFAULT_ROUTER);

    private final BytecodePatchRouter router;
    private final Set<String> targetInternalNames;

    private static BytecodePatchRouter buildRouter(final BytecodePatchRouter.PatchStep fallbackPatcher) {
        final BytecodePatchRouter.Builder builder = BytecodePatchRouter.builder()
                .prefix(DirectTextureUploadPatcher.SHADER_PACKAGE_PREFIX, DirectTextureUploadPatcher::tryPatch)
                .exact(ImageDecodePatcher.UT_IMAGE, ImageDecodePatcher::tryPatch)
                .exact(ImageDecodePatcher.IMAGE_RESOURCE, ImageDecodePatcher::tryPatch)
                .exact(ModelOpenFlowPatcher.MODEL_SOURCE_COMPANION, ModelOpenFlowPatcher::tryPatch)
                .exact(ModelVerifyAssertionPatcher.TARGET, ModelVerifyAssertionPatcher::tryPatch)
                .exact(DropCompletePatcher.EVENT_DROP_HELPER, DropCompletePatcher::tryPatch)
                .exact(ModelOpenFlowPatcher.DOCUMENT_LOADER, ModelOpenFlowPatcher::tryPatch)
                .exact(
                        PrimitiveArrayDeserializerPatcher.FLOAT.targetInternalName(),
                        PrimitiveArrayDeserializerPatcher.FLOAT::tryPatch)
                .exact(
                        PrimitiveArrayDeserializerPatcher.INT.targetInternalName(),
                        PrimitiveArrayDeserializerPatcher.INT::tryPatch)
                .exact(ArchiveReadPatcher.ARCHIVE_READER, ArchiveReadPatcher::tryPatch)
                .exact(ArchiveReadPatcher.GRAPHICS_READ_LAMBDA, ArchiveReadPatcher::tryPatch)
                .exact(ArchiveReadPatcher.SERIALIZE_READ_LAMBDA, ArchiveReadPatcher::tryPatch)
                .exact(BufferedRandomAccessReadPatcher.TARGET, BufferedRandomAccessReadPatcher::tryPatch)
                .exact(
                        DeserializeGcElisionPatcher.TARGET_INTERNAL_NAME,
                        DeserializeGcElisionPatcher::tryPatch,
                        StreamingXmlDeserializePatcher::tryPatch)
                .exact(
                        DeserializeReflectFastPatcher.PROPERTY_SET_INTERNAL_NAME,
                        DeserializeReflectFastPatcher::tryPatch)
                .exact(
                        DeserializeReflectFastPatcher.CLASS_SERIALIZER_INTERNAL_NAME,
                        DeserializeReflectFastPatcher::tryPatch)
                .candidate(
                        ExtendedInterpolationParallelPatcher::isSupportedTarget,
                        ExtendedInterpolationParallelPatcher::tryPatch)
                .candidate(
                        ParameterPaletteCoalescePatcher::isSupportedTarget, ParameterPaletteCoalescePatcher::tryPatch)
                .candidate(DeserializeGcElisionPatcher::isCandidateTarget, DeserializeGcElisionPatcher::tryPatch)
                .claim(SaxBuilderFastPatcher::isCandidateTarget, SaxBuilderFastPatcher::tryPatch);
        if (fallbackPatcher != null) {
            builder.otherwise(fallbackPatcher);
        }
        return builder.build();
    }

    private static Set<String> buildTargetInternalNames(
            final BytecodePatchRouter router, final Set<String> extraTargetInternalNames) {
        final Set<String> names = new LinkedHashSet<>(router.exactInternalNames());
        names.add(ExtendedInterpolationParallelPatcher.GAME_MOTION_SET);
        names.add(ExtendedInterpolationParallelPatcher.EXT_INTERP_EXTENSION);
        names.add(ParameterPaletteCoalescePatcher.UPDATE_MANAGER);
        names.add(ParameterPaletteCoalescePatcher.DOC_LOAD_CONTROLLER);
        names.addAll(extraTargetInternalNames);
        return Set.copyOf(names);
    }

    private static Set<String> buildTargetPackagePrefixes(final BytecodePatchRouter router) {
        final Set<String> prefixes = new LinkedHashSet<>(router.prefixInternalNames());
        prefixes.add(DeserializeGcElisionPatcher.APP_CTRL_IMPL_PREFIX);
        prefixes.add(ParameterPaletteCoalescePatcher.PARAM_PALETTE_PREFIX);
        prefixes.add(SaxBuilderFastPatcher.UTIL_PACKAGE_PREFIX);
        return Set.copyOf(prefixes);
    }

    /**
     * Constructs the model-open acceleration transformer for modelopen-package routes only.
     */
    public ModelOpenAccelerationTransformer() {
        this.router = DEFAULT_ROUTER;
        this.targetInternalNames = DEFAULT_TARGET_INTERNAL_NAMES;
    }

    /**
     * Constructs the model-open acceleration transformer with an optional tail fallback patcher
     * and its declared target internal names.
     *
     * @param extraTargetInternalNames additional exact target class names handled by the fallback
     * @param fallbackPatcher optional tail patch step invoked for unmatched classes
     */
    public ModelOpenAccelerationTransformer(
            final Set<String> extraTargetInternalNames, final BytecodePatchRouter.PatchStep fallbackPatcher) {
        Objects.requireNonNull(extraTargetInternalNames, "extraTargetInternalNames");
        this.router = fallbackPatcher == null ? DEFAULT_ROUTER : buildRouter(fallbackPatcher);
        this.targetInternalNames = buildTargetInternalNames(this.router, extraTargetInternalNames);
    }

    @Override
    public Set<String> targetInternalNames() {
        return targetInternalNames;
    }

    @Override
    public Set<String> targetPackagePrefixes() {
        return TARGET_PACKAGE_PREFIXES;
    }

    @Override
    public boolean isPrefixWorkComplete(final ClassLoader loader) {
        return DirectTextureUploadPatcher.isCompletedFor(loader)
                && DeserializeGcElisionPatcher.isAppCtrlCompletedFor(loader)
                && SaxBuilderFastPatcher.isCompletedFor(loader);
    }

    @Override
    public byte[] transform(
            final ClassLoader loader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] classfileBuffer) {
        return router.route(className, loader, classfileBuffer);
    }
}
