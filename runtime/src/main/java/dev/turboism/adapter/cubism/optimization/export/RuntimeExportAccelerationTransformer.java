package dev.turboism.adapter.cubism.optimization.export;

import dev.turboism.adapter.cubism.optimization.BytecodePatchRouter;
import dev.turboism.adapter.cubism.optimization.BytecodePatchRouter.PatchStep;
import dev.turboism.adapter.cubism.optimization.ModuleClassFileTransformer;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import java.security.ProtectionDomain;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Coordinates JVMTI/agent bytecode acceleration for Cubism runtime file export.
 *
 * <p>Applies structural, version-agnostic optimizations across archive naming, export clone image
 * and primitive-array transfer, throwaway deformer Undo elision, multi-page atlas rebuilds, edge
 * processing, downscaling, parallel lossless PNG encoding, linear-time unboxed MOC3 serialization,
 * and motion3/physics3 JSON formatting without leaking ASM types in its public API.</p>
 *
 * <p>The dispatch lives in one {@link BytecodePatchRouter} declaration. Additional sibling patchers
 * (such as save and atlas routes) are composed via route contributors at the {@code adapter.cubism}
 * layer so optimization feature sub-packages remain mutually isolated.</p>
 */
public final class RuntimeExportAccelerationTransformer
        implements ModuleClassFileTransformer, TargetedClassFileTransformer {

    private static final String EXPORTER_PACKAGE_PREFIX = "com/live2d/cubism/doc/model/exporter/";

    private static final BytecodePatchRouter DEFAULT_ROUTER = buildRouter(List.of());
    private static final Set<String> DEFAULT_TARGET_INTERNAL_NAMES = Set.copyOf(DEFAULT_ROUTER.exactInternalNames());

    private final BytecodePatchRouter router;
    private final Set<String> targetInternalNames;
    private final Set<String> targetPackagePrefixes;

    private static BytecodePatchRouter buildRouter(
            final List<Consumer<BytecodePatchRouter.Builder>> routeContributors) {
        final BytecodePatchRouter.Builder builder = BytecodePatchRouter.builder()
                .exact(
                        CArrayListMutationEpochPatcher.TARGET,
                        (internalName, loader, classfileBuffer) ->
                                CArrayListMutationEpochPatcher.patch(classfileBuffer))
                .exact(
                        ArchiveWriterPatcher.TARGET,
                        (internalName, loader, classfileBuffer) -> ArchiveWriterPatcher.patch(loader, classfileBuffer))
                .exact(
                        PngExportPatcher.TARGET,
                        (internalName, loader, classfileBuffer) -> PngExportPatcher.patch(classfileBuffer),
                        PatchStep.whenAdmitted(
                                ExportCloneBypassPatcher::isClonerCandidate,
                                (internalName, loader, classfileBuffer) ->
                                        ExportCloneBypassPatcher.patch(internalName, classfileBuffer)),
                        (internalName, loader, classfileBuffer) ->
                                MocBuilderPatcher.patch(internalName, classfileBuffer))
                .exact(
                        PngExportPatcher.MODEL_EXPORTER_TARGET,
                        (internalName, loader, classfileBuffer) -> PngExportPatcher.patchModelExporter(classfileBuffer),
                        PatchStep.whenAdmitted(
                                ExportDiskWritePatcher::isSupportedTarget, ExportDiskWritePatcher::patch),
                        (internalName, loader, classfileBuffer) ->
                                MocBuilderPatcher.patch(internalName, classfileBuffer))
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
                                ExportCloneBypassPatcher.patch(internalName, classfileBuffer))
                .exact(
                        ExportCloneBypassPatcher.FLOAT_ARRAY_SERIALIZER_TARGET,
                        (internalName, loader, classfileBuffer) ->
                                ExportCloneBypassPatcher.patch(internalName, classfileBuffer))
                .exact(
                        ExportCloneBypassPatcher.INT_ARRAY_SERIALIZER_TARGET,
                        (internalName, loader, classfileBuffer) ->
                                ExportCloneBypassPatcher.patch(internalName, classfileBuffer))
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
                                EdgeAndDownscalePatcher.patch(internalName, classfileBuffer))
                .exact(
                        EdgeAndDownscalePatcher.EDGE_CLEAN_TARGET,
                        (internalName, loader, classfileBuffer) ->
                                EdgeAndDownscalePatcher.patch(internalName, classfileBuffer))
                .exact(
                        EdgeAndDownscalePatcher.EDGE_CLEAN_UTIL_C,
                        (internalName, loader, classfileBuffer) ->
                                EdgeAndDownscalePatcher.patch(internalName, classfileBuffer))
                .exact(
                        EdgeAndDownscalePatcher.EDGE_CLEAN_UTIL_D,
                        (internalName, loader, classfileBuffer) ->
                                EdgeAndDownscalePatcher.patch(internalName, classfileBuffer))
                .exact(
                        MocBuilderPatcher.UTIL_BYTE_STREAM_TARGET,
                        (internalName, loader, classfileBuffer) ->
                                MocBuilderPatcher.patch(internalName, classfileBuffer));
        for (final Consumer<BytecodePatchRouter.Builder> contributor : routeContributors) {
            Objects.requireNonNull(contributor, "routeContributor").accept(builder);
        }
        return builder.claim(EdgeAndDownscalePatcher::isDownscaleCandidate, EdgeAndDownscalePatcher::patchDownscale)
                .claim(
                        internalName -> internalName.startsWith(EXPORTER_PACKAGE_PREFIX),
                        PatchStep.whenAdmitted(
                                ExportDiskWritePatcher::isSupportedTarget, ExportDiskWritePatcher::patch),
                        PatchStep.whenAdmitted(
                                ExportCloneBypassPatcher::isClonerCandidate,
                                (internalName, loader, classfileBuffer) ->
                                        ExportCloneBypassPatcher.patch(internalName, classfileBuffer)),
                        (internalName, loader, classfileBuffer) ->
                                MocBuilderPatcher.patch(internalName, classfileBuffer))
                .claim(
                        MotionExportPatcher::isSupportedTarget,
                        (internalName, loader, classfileBuffer) ->
                                MotionExportPatcher.patch(internalName, classfileBuffer))
                .build();
    }

    private static Set<String> buildTargetPackagePrefixes(final BytecodePatchRouter router) {
        final Set<String> prefixes = new LinkedHashSet<>(router.prefixInternalNames());
        prefixes.add(EXPORTER_PACKAGE_PREFIX);
        prefixes.add(EdgeAndDownscalePatcher.UTIL_PACKAGE_PREFIX);
        prefixes.add(MotionExportPatcher.ANIMATION_IO_PREFIX);
        prefixes.add(MotionExportPatcher.PHYSICS_IO_PREFIX);
        return Set.copyOf(prefixes);
    }

    /** Constructs the runtime export acceleration transformer with export-package routes only. */
    public RuntimeExportAccelerationTransformer() {
        this.router = DEFAULT_ROUTER;
        this.targetInternalNames = DEFAULT_TARGET_INTERNAL_NAMES;
        this.targetPackagePrefixes = buildTargetPackagePrefixes(DEFAULT_ROUTER);
    }

    /**
     * Constructs the runtime export acceleration transformer with additional route contributors
     * composed onto the same {@link BytecodePatchRouter}.
     *
     * @param routeContributors ordered route contributors to append before predicate routes
     */
    public RuntimeExportAccelerationTransformer(final List<Consumer<BytecodePatchRouter.Builder>> routeContributors) {
        Objects.requireNonNull(routeContributors, "routeContributors");
        this.router = routeContributors.isEmpty() ? DEFAULT_ROUTER : buildRouter(routeContributors);
        this.targetInternalNames = Set.copyOf(this.router.exactInternalNames());
        this.targetPackagePrefixes = buildTargetPackagePrefixes(this.router);
    }

    @Override
    public Set<String> targetInternalNames() {
        return targetInternalNames;
    }

    @Override
    public Set<String> targetPackagePrefixes() {
        return targetPackagePrefixes;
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
        return router.route(className, loader, classfileBuffer);
    }
}
