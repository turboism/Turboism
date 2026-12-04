package dev.turboism.adapter.cubism.optimization.export;

import dev.turboism.adapter.cubism.optimization.BytecodePatchRouter;
import dev.turboism.adapter.cubism.optimization.BytecodePatchRouter.PatchStep;
import dev.turboism.adapter.cubism.optimization.save.BufferedRandomAccessPatcher;
import dev.turboism.adapter.cubism.optimization.save.PrimitiveArraySerializerPatcher;
import dev.turboism.adapter.cubism.optimization.save.StreamingXmlArchivePatcher;
import dev.turboism.adapter.cubism.optimization.save.UtImagePngPatcher;
import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;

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
public final class RuntimeExportAccelerationTransformer implements ClassFileTransformer {

    /**
     * Dispatches one class to its reviewed runtime-export patchers.
     *
     * <p>The tail route admits each patcher separately because several patchers rewrite the same
     * host class; chaining them keeps the accumulated bytes for the next patcher.</p>
     */
    private static final BytecodePatchRouter ROUTER = BytecodePatchRouter.builder()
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

    /** Constructs the runtime export acceleration transformer. */
    public RuntimeExportAccelerationTransformer() {}

    @Override
    public byte[] transform(
            final ClassLoader loader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] classfileBuffer) {
        return transform(null, loader, className, classBeingRedefined, protectionDomain, classfileBuffer);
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
