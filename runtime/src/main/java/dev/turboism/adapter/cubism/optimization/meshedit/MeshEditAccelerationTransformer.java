package dev.turboism.adapter.cubism.optimization.meshedit;

import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.adapter.cubism.optimization.TransformOutcome;
import dev.turboism.core.runtime.work.FatalErrors;
import java.security.ProtectionDomain;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Coordinates fail-closed premain bytecode acceleration for Cubism interactive mesh-edit
 * geometry, overlay rendering, soft selection, triangulation, Auto-Mesh, and topology lookups.
 */
public final class MeshEditAccelerationTransformer implements TargetedClassFileTransformer {

    @FunctionalInterface
    private interface ClassPatcher {
        byte[] patch(String className, byte[] classBytes, ClassLoader loader);
    }

    private static final Map<String, ClassPatcher> EXACT_PATCHERS = Map.ofEntries(
            Map.entry(MeshEditGeometryPatcher.PITD_COMPANION_INTERNAL, MeshEditGeometryPatcher::patch),
            Map.entry(MeshEditGeometryPatcher.PIT_COMPANION_INTERNAL, MeshEditGeometryPatcher::patch),
            Map.entry(MeshEditGeometryPatcher.MESH_UTILS_INTERNAL, MeshEditGeometryPatcher::patch),
            Map.entry(MeshEditGeometryPatcher.MESH_GEN_TRANSFORMER_INTERNAL, MeshEditGeometryPatcher::patch),
            Map.entry(MeshEditGeometryPatcher.DRAW_EDITABLE_MESH_INTERNAL, MeshEditGeometryPatcher::patch),
            Map.entry(MeshEditGeometryPatcher.DRAW_ARTMESH_SELECTION_INTERNAL, MeshEditGeometryPatcher::patch),
            Map.entry(MeshEditTopologyPatcher.TRIANGULATION_G_INTERNAL, MeshEditTopologyPatcher::patch),
            Map.entry(MeshEditTopologyPatcher.EDITABLE_MESH_HELPER_INTERNAL, MeshEditTopologyPatcher::patch),
            Map.entry(MeshEditTopologyPatcher.MESH_HANDLER_INTERNAL, MeshEditTopologyPatcher::patch),
            Map.entry(MeshEditTopologyPatcher.G_EDITABLE_MESH_INTERNAL, MeshEditTopologyPatcher::patch),
            Map.entry(MeshEditMutationPatcher.ART_MESH_FORM_INTERNAL, MeshEditMutationPatcher::patch),
            Map.entry(MeshEditMutationPatcher.ART_MESH_SOURCE_INTERNAL, MeshEditMutationPatcher::patch),
            Map.entry(MeshEditMutationPatcher.MESH_POINT_REF_INTERNAL, MeshEditMutationPatcher::patch),
            Map.entry(MeshEditMutationPatcher.ART_MESH_INTERNAL, MeshEditMutationPatcher::patch),
            Map.entry(AutoMeshThinningPatcher.THINNING_TARGET_INTERNAL, AutoMeshThinningPatcher::patch),
            Map.entry(AutoMeshContourPatcher.CONTOUR_TARGET_INTERNAL, AutoMeshContourPatcher::patch),
            Map.entry(AutoMeshPolygonMakerPatcher.POLYGON_MAKER_TARGET_INTERNAL, AutoMeshPolygonMakerPatcher::patch),
            Map.entry(SubdivisionUtilsPatcher.SUBDIVISION_UTILS_INTERNAL, SubdivisionUtilsPatcher::patch));

    private static final Set<String> TARGET_INTERNAL_NAMES = buildTargetInternalNames();

    private static Set<String> buildTargetInternalNames() {
        final Set<String> targets = new LinkedHashSet<>(EXACT_PATCHERS.keySet());
        targets.addAll(MeshSubdividePatcher.SUPPORTED_INTERNAL_NAMES);
        return Set.copyOf(targets);
    }

    /** Transformation disposition recorded per target host class. */
    public enum Outcome {
        /** Transformer has not observed any supported host class yet. */
        NOT_APPLICABLE,
        /** Target class matched and was rewritten successfully. */
        PATCHED,
        /** Target class failed structural verification; host bytes remained unchanged. */
        SHAPE_REJECTED
    }

    private final TransformOutcome<Outcome> lastOutcome = new TransformOutcome<>(Outcome.NOT_APPLICABLE);
    private final Map<String, Outcome> outcomes = new ConcurrentHashMap<>();
    private final Map<String, String> diagnostics = new ConcurrentHashMap<>();

    /** Constructs the interactive mesh-edit bytecode transformer. */
    public MeshEditAccelerationTransformer() {}

    @Override
    public Set<String> targetInternalNames() {
        return TARGET_INTERNAL_NAMES;
    }

    /**
     * Returns the most recent transformation outcome across supported mesh-edit classes.
     *
     * @return latest recorded {@link Outcome}
     */
    public Outcome outcome() {
        return lastOutcome.outcome();
    }

    /**
     * Returns the diagnostic recorded with the most recent transformation attempt.
     *
     * @return failure reason or empty string on success
     */
    public String diagnostic() {
        return lastOutcome.diagnostic();
    }

    /**
     * Returns the outcome recorded for a specific internal host class name.
     *
     * @param internalClassName JVM internal class name such as {@code com/live2d/...}
     * @return recorded {@link Outcome}, or {@link Outcome#NOT_APPLICABLE}
     */
    public Outcome outcomeFor(final String internalClassName) {
        return internalClassName == null
                ? Outcome.NOT_APPLICABLE
                : outcomes.getOrDefault(internalClassName, Outcome.NOT_APPLICABLE);
    }

    /**
     * Returns the diagnostic message recorded for a specific internal host class name.
     *
     * @param internalClassName JVM internal class name such as {@code com/live2d/...}
     * @return failure message or empty string
     */
    public String diagnosticFor(final String internalClassName) {
        return internalClassName == null ? "" : diagnostics.getOrDefault(internalClassName, "");
    }

    @Override
    public byte[] transform(
            final ClassLoader loader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] classfileBuffer) {
        if (classfileBuffer == null || className == null || classBeingRedefined != null) {
            return null;
        }
        final ClassPatcher exactPatcher = EXACT_PATCHERS.get(className);
        final boolean subdivideTarget = exactPatcher == null && MeshSubdividePatcher.supports(className);
        if (exactPatcher == null && !subdivideTarget) {
            return null;
        }
        try {
            if (MeshEditAsmSupport.isAlreadyInstrumented(MeshEditAsmSupport.newClassReader(classfileBuffer))) {
                return null;
            }
            final byte[] patched;
            if (exactPatcher != null) {
                patched = exactPatcher.patch(className, classfileBuffer, loader);
            } else {
                patched = MeshSubdividePatcher.patchIfMatched(className, classfileBuffer, loader);
                if (patched == null) {
                    return null;
                }
            }
            if (patched == null) {
                recordFailure(className, "Patcher returned null for " + className);
                return null;
            }
            outcomes.put(className, Outcome.PATCHED);
            diagnostics.put(className, "");
            lastOutcome.record(Outcome.PATCHED, "");
            return patched;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            recordFailure(className, failure.getClass().getSimpleName() + ": " + failure.getMessage());
            return null;
        }
    }

    private void recordFailure(final String className, final String message) {
        if (MeshEditTopologyPatcher.G_EDITABLE_MESH_INTERNAL.equals(className)) {
            MeshEditTopologyPatcher.setEditableMeshPatched(false);
        }
        MeshEditMutationPatcher.markRejected(className);
        final String safeMessage = message == null ? "" : message;
        outcomes.put(className, Outcome.SHAPE_REJECTED);
        diagnostics.put(className, safeMessage);
        lastOutcome.record(Outcome.SHAPE_REJECTED, safeMessage);
    }
}
