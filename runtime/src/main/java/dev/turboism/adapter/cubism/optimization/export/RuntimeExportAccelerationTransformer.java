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

    private static final String EXPORTER_PACKAGE_PREFIX = "com/live2d/cubism/doc/model/exporter/";

    /**
     * Dispatches one class to its reviewed runtime-export patchers.
     *
     * <p>All fixed class-name targets resolve in O(1) via exact routes (chaining every patcher that
     * rewrites the same host class in declaration order), leaving only dynamic prefix-scoped
     * structural patchers on the predicate path.</p>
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
            .exact(
                    AtlasParallelPatcher.TARGET,
                    (internalName, loader, classfileBuffer) ->
                            AtlasParallelPatcher.patch(internalName, classfileBuffer))
            .exact(
                    AtlasParallelPatcher.TEXTURE_MANAGER_TARGET,
                    (internalName, loader, classfileBuffer) ->
                            AtlasParallelPatcher.patch(internalName, classfileBuffer))
            .exact(
                    PngExportPatcher.TARGET,
                    (internalName, loader, classfileBuffer) -> PngExportPatcher.patch(classfileBuffer),
                    PatchStep.whenAdmitted(
                            ExportCloneBypassPatcher::isClonerCandidate,
                            (internalName, loader, classfileBuffer) ->
                                    ExportCloneBypassPatcher.patch(internalName, classfileBuffer)),
                    (internalName, loader, classfileBuffer) -> MocBuilderPatcher.patch(internalName, classfileBuffer))
            .exact(
                    PngExportPatcher.MODEL_EXPORTER_TARGET,
                    (internalName, loader, classfileBuffer) -> PngExportPatcher.patchModelExporter(classfileBuffer),
                    PatchStep.whenAdmitted(
                            ExportDiskWritePatcher::isSupportedTarget,
                            (internalName, loader, classfileBuffer) ->
                                    ExportDiskWritePatcher.patch(internalName, loader, classfileBuffer)),
                    (internalName, loader, classfileBuffer) -> MocBuilderPatcher.patch(internalName, classfileBuffer))
            .exact(
                    ExportCloneBypassPatcher.IMAGE_RESOURCE_TARGET,
                    (internalName, loader, classfileBuffer) ->
                            ExportCloneBypassPatcher.patch(internalName, classfileBuffer))
            .exact(
                    ExportCloneBypassPatcher.WRITABLE_IMAGE_TARGET,
                    (internalName, loader, classfileBuffer) ->
                            ExportCloneBypassPatcher.patch(internalName, classfileBuffer))
            .exact(
                    ExportCloneBypassPatcher.TEXTURE_ATLAS_TARGET,
                    (internalName, loader, classfileBuffer) ->
                            ExportCloneBypassPatcher.patch(internalName, classfileBuffer))
            .exact(
                    ExportCloneBypassPatcher.UU_SERIALIZE_TARGET,
                    (internalName, loader, classfileBuffer) ->
                            ExportCloneBypassPatcher.patch(internalName, classfileBuffer),
                    StreamingXmlArchivePatcher::tryPatch)
            .exact(
                    ExportCloneBypassPatcher.FLOAT_ARRAY_SERIALIZER_TARGET,
                    (internalName, loader, classfileBuffer) ->
                            ExportCloneBypassPatcher.patch(internalName, classfileBuffer),
                    PrimitiveArraySerializerPatcher::tryPatch)
            .exact(
                    ExportCloneBypassPatcher.INT_ARRAY_SERIALIZER_TARGET,
                    (internalName, loader, classfileBuffer) ->
                            ExportCloneBypassPatcher.patch(internalName, classfileBuffer),
                    PrimitiveArraySerializerPatcher::tryPatch)
            .exact(
                    ExportCloneBypassPatcher.DOUBLE_ARRAY_SERIALIZER_TARGET,
                    (internalName, loader, classfileBuffer) ->
                            ExportCloneBypassPatcher.patch(internalName, classfileBuffer))
            .exact(
                    ExportCloneBypassPatcher.BOOLEAN_ARRAY_SERIALIZER_TARGET,
                    (internalName, loader, classfileBuffer) ->
                            ExportCloneBypassPatcher.patch(internalName, classfileBuffer))
            .exact(
                    ExportCloneBypassPatcher.DEFORMER_REPARENT_TARGET,
                    (internalName, loader, classfileBuffer) ->
                            ExportCloneBypassPatcher.patch(internalName, classfileBuffer))
            .exact(
                    EdgeAndDownscalePatcher.EDGE_EXTEND_TARGET,
                    (internalName, loader, classfileBuffer) ->
                            EdgeAndDownscalePatcher.patch(internalName, loader, classfileBuffer))
            .exact(
                    EdgeAndDownscalePatcher.EDGE_CLEAN_TARGET,
                    (internalName, loader, classfileBuffer) ->
                            EdgeAndDownscalePatcher.patch(internalName, loader, classfileBuffer))
            .exact(
                    EdgeAndDownscalePatcher.EDGE_CLEAN_UTIL_C,
                    (internalName, loader, classfileBuffer) ->
                            EdgeAndDownscalePatcher.patch(internalName, loader, classfileBuffer))
            .exact(
                    EdgeAndDownscalePatcher.EDGE_CLEAN_UTIL_D,
                    (internalName, loader, classfileBuffer) ->
                            EdgeAndDownscalePatcher.patch(internalName, loader, classfileBuffer))
            .exact(
                    MocBuilderPatcher.UTIL_BYTE_STREAM_TARGET,
                    (internalName, loader, classfileBuffer) -> MocBuilderPatcher.patch(internalName, classfileBuffer))
            .claim(EdgeAndDownscalePatcher::isDownscaleCandidate, EdgeAndDownscalePatcher::patchDownscale)
            .claim(
                    internalName -> internalName.startsWith(EXPORTER_PACKAGE_PREFIX),
                    PatchStep.whenAdmitted(
                            ExportDiskWritePatcher::isSupportedTarget,
                            (internalName, loader, classfileBuffer) ->
                                    ExportDiskWritePatcher.patch(internalName, loader, classfileBuffer)),
                    PatchStep.whenAdmitted(
                            ExportCloneBypassPatcher::isClonerCandidate,
                            (internalName, loader, classfileBuffer) ->
                                    ExportCloneBypassPatcher.patch(internalName, classfileBuffer)),
                    (internalName, loader, classfileBuffer) -> MocBuilderPatcher.patch(internalName, classfileBuffer))
            .claim(
                    MotionExportPatcher::isSupportedTarget,
                    (internalName, loader, classfileBuffer) -> MotionExportPatcher.patch(internalName, classfileBuffer))
            .build();

    private static final Set<String> TARGET_INTERNAL_NAMES = Set.copyOf(ROUTER.exactInternalNames());
    private static final Set<String> TARGET_PACKAGE_PREFIXES = buildTargetPackagePrefixes();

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
    public boolean isPrefixWorkComplete(final ClassLoader loader) {
        return EdgeAndDownscalePatcher.isDownscaleCompletedFor(loader) && ExportDiskWritePatcher.isCompletedFor(loader);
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
