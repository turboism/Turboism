package dev.turboism.adapter.cubism.optimization.export;

import dev.turboism.adapter.cubism.optimization.BytecodePatchRouter;
import dev.turboism.adapter.cubism.optimization.BytecodePatchRouter.PatchStep;
import dev.turboism.adapter.cubism.optimization.ModuleClassFileTransformer;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.adapter.cubism.optimization.save.BufferedRandomAccessPatcher;
import dev.turboism.adapter.cubism.optimization.save.PrimitiveArraySerializerPatcher;
import dev.turboism.adapter.cubism.optimization.save.StreamingXmlArchivePatcher;
import dev.turboism.adapter.cubism.optimization.save.UtImagePngPatcher;
import java.security.ProtectionDomain;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Coordinates JVMTI/agent bytecode acceleration for Cubism runtime file export.
 *
 * <p>Applies structural, version-agnostic optimizations across archive naming, export clone image
 * and primitive-array transfer, throwaway deformer Undo elision, multi-page atlas rebuilds, edge
 * processing, downscaling, parallel lossless PNG encoding, linear-time unboxed MOC3 serialization,
 * and motion3/physics3 JSON formatting without leaking ASM types in its public API.</p>
 *
 * <p>The dispatch lives in one {@link BytecodePatchRouter} declaration. Four routes own their class
 * exclusively; the tail route hands every remaining class to the ordered patcher chain, so one host
 * class still reaches every patcher that applies to it.</p>
 */
public final class RuntimeExportAccelerationTransformer
        implements ModuleClassFileTransformer, TargetedClassFileTransformer {

    /**
     * Dispatches one class to its reviewed runtime-export patchers.
     *
     * <p>The tail route admits each patcher separately because several patchers rewrite the same
     * host class; chaining them keeps the accumulated bytes for the next patcher.</p>
     */
    private static final BytecodePatchRouter ROUTER = BytecodePatchRouter.builder()
            .exact(
                    CArrayListMutationEpochPatcher.TARGET,
                    (internalName, loader, classfileBuffer) -> CArrayListMutationEpochPatcher.patch(classfileBuffer))
            .exact(
                    ArchiveWriterPatcher.TARGET,
                    (internalName, loader, classfileBuffer) -> ArchiveWriterPatcher.patch(loader, classfileBuffer))
            .exact(BufferedRandomAccessPatcher.TARGET, BufferedRandomAccessPatcher::tryPatch)
            .exact(UtImagePngPatcher.TARGET, UtImagePngPatcher::tryPatch)
            .claim(
                    AtlasParallelPatcher::isSupportedTarget,
                    (internalName, loader, classfileBuffer) ->
                            AtlasParallelPatcher.patch(internalName, classfileBuffer))
            .otherwise(
                    PatchStep.whenAdmitted(
                            PngExportPatcher.TARGET::equals,
                            (internalName, loader, classfileBuffer) -> PngExportPatcher.patch(classfileBuffer)),
                    PatchStep.whenAdmitted(
                            PngExportPatcher.MODEL_EXPORTER_TARGET::equals,
                            (internalName, loader, classfileBuffer) ->
                                    PngExportPatcher.patchModelExporter(classfileBuffer)),
                    PatchStep.whenAdmitted(
                            ExportDiskWritePatcher::isSupportedTarget,
                            (internalName, loader, classfileBuffer) ->
                                    ExportDiskWritePatcher.patch(internalName, classfileBuffer)),
                    PatchStep.whenAdmitted(
                            ExportCloneBypassPatcher::isSupportedTarget,
                            (internalName, loader, classfileBuffer) ->
                                    ExportCloneBypassPatcher.patch(internalName, classfileBuffer)),
                    PatchStep.whenAdmitted(
                            PrimitiveArraySerializerPatcher::isSupportedTarget,
                            PrimitiveArraySerializerPatcher::tryPatch),
                    PatchStep.whenAdmitted(
                            StreamingXmlArchivePatcher.TARGET::equals, StreamingXmlArchivePatcher::tryPatch),
                    PatchStep.whenAdmitted(
                            EdgeAndDownscalePatcher::isSupportedTarget,
                            (internalName, loader, classfileBuffer) ->
                                    EdgeAndDownscalePatcher.patch(internalName, classfileBuffer)),
                    PatchStep.whenAdmitted(
                            MocBuilderPatcher::isSupportedTarget,
                            (internalName, loader, classfileBuffer) ->
                                    MocBuilderPatcher.patch(internalName, classfileBuffer)),
                    PatchStep.whenAdmitted(
                            MotionExportPatcher::isSupportedTarget,
                            (internalName, loader, classfileBuffer) ->
                                    MotionExportPatcher.patch(internalName, classfileBuffer)))
            .build();

    private static final String EXPORTER_PACKAGE_PREFIX = "com/live2d/cubism/doc/model/exporter/";
    private static final Set<String> TARGET_INTERNAL_NAMES = buildTargetInternalNames();
    private static final Set<String> TARGET_PACKAGE_PREFIXES = buildTargetPackagePrefixes();

    private static Set<String> buildTargetInternalNames() {
        final Set<String> names = new LinkedHashSet<>(ROUTER.exactInternalNames());
        names.add(AtlasParallelPatcher.TARGET);
        names.add(AtlasParallelPatcher.TEXTURE_MANAGER_TARGET);
        names.add(PngExportPatcher.TARGET);
        names.add(PngExportPatcher.MODEL_EXPORTER_TARGET);
        names.add(ExportCloneBypassPatcher.IMAGE_RESOURCE_TARGET);
        names.add(ExportCloneBypassPatcher.WRITABLE_IMAGE_TARGET);
        names.add(ExportCloneBypassPatcher.TEXTURE_ATLAS_TARGET);
        names.add(ExportCloneBypassPatcher.UU_SERIALIZE_TARGET);
        names.add(ExportCloneBypassPatcher.FLOAT_ARRAY_SERIALIZER_TARGET);
        names.add(ExportCloneBypassPatcher.INT_ARRAY_SERIALIZER_TARGET);
        names.add(ExportCloneBypassPatcher.DOUBLE_ARRAY_SERIALIZER_TARGET);
        names.add(ExportCloneBypassPatcher.BOOLEAN_ARRAY_SERIALIZER_TARGET);
        names.add(ExportCloneBypassPatcher.DEFORMER_REPARENT_TARGET);
        names.addAll(PrimitiveArraySerializerPatcher.targetInternalNames());
        names.add(StreamingXmlArchivePatcher.TARGET);
        names.add(EdgeAndDownscalePatcher.EDGE_EXTEND_TARGET);
        names.add(EdgeAndDownscalePatcher.EDGE_CLEAN_TARGET);
        names.add(EdgeAndDownscalePatcher.EDGE_CLEAN_UTIL_C);
        names.add(EdgeAndDownscalePatcher.EDGE_CLEAN_UTIL_D);
        names.add(MocBuilderPatcher.UTIL_BYTE_STREAM_TARGET);
        return Set.copyOf(names);
    }

    private static Set<String> buildTargetPackagePrefixes() {
        final Set<String> prefixes = new LinkedHashSet<>(ROUTER.prefixInternalNames());
        prefixes.add(EXPORTER_PACKAGE_PREFIX);
        prefixes.add(EdgeAndDownscalePatcher.UTIL_PACKAGE_PREFIX);
        prefixes.add(MotionExportPatcher.ANIMATION_IO_PREFIX);
        prefixes.add(MotionExportPatcher.PHYSICS_IO_PREFIX);
        return Set.copyOf(prefixes);
    }

    /** Constructs the runtime export acceleration transformer. */
    public RuntimeExportAccelerationTransformer() {}

    @Override
    public Set<String> targetInternalNames() {
        return TARGET_INTERNAL_NAMES;
    }

    @Override
    public Set<String> targetPackagePrefixes() {
        return TARGET_PACKAGE_PREFIXES;
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader loader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] classfileBuffer) {
        if (classfileBuffer == null || className == null || classBeingRedefined != null) {
            return null;
        }
        return ROUTER.route(className, loader, classfileBuffer);
    }
}
