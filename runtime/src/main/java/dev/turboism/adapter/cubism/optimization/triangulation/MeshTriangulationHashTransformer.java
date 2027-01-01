package dev.turboism.adapter.cubism.optimization.triangulation;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.OptimizationMeshHostNames;
import dev.turboism.adapter.cubism.optimization.TransformOutcome;
import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;

/**
 * Exact-selector transformer for the host triangulator's constant hash.
 *
 * <p>It rewrites one class only, and only when {@link MeshTriangulationHashPatcher} recognises the
 * reviewed field layout and {@code hashCode} body. Every other class, and every unrecognised
 * shape, is returned untouched. The transformer is non-retransforming, so it can only act on the
 * first definition — a class the host has already loaded is never patched behind its back.</p>
 */
public final class MeshTriangulationHashTransformer implements ClassFileTransformer {

    /** Internal name of the reviewed host class; nothing else is eligible. */
    static final String TARGET_INTERNAL_NAME = OptimizationMeshHostNames.TARGET_INTERNAL_NAME5;
    /** Descriptor of the corner point type referenced by the target's three fields. */
    static final String POINT_DESCRIPTOR = "Lcom/live2d/graphics3d/editableMesh/triangulation/TriPoint;";
    /** What the transformer concluded, for diagnostics and tests. */
    public enum Outcome {
        /** The target has not been defined yet. */
        NONE,
        /** The target was defined with the reviewed body and was patched. */
        PATCHED,
        /** The target was defined but its body differs from the reviewed shape. */
        SHAPE_REJECTED
    }

    private final MeshTriangulationHashPatcher patcher =
            new MeshTriangulationHashPatcher(TARGET_INTERNAL_NAME, POINT_DESCRIPTOR);
    private final TransformOutcome<Outcome> outcome = new TransformOutcome<>(Outcome.NONE);

    /** Creates a new {@code MeshTriangulationHashTransformer} instance. */
    public MeshTriangulationHashTransformer() {}

    /**
     * Latest observed outcome; {@code NONE} until the target class has been defined.
     *
     * @return the outcome
     */
    public Outcome outcome() {
        return outcome.outcome();
    }

    /**
     * Human-readable detail for a non-clean outcome, or the empty string.
     *
     * @return the diagnostic
     */
    public String diagnostic() {
        return outcome.diagnostic();
    }

    @Override
    public byte[] transform(
            final ClassLoader loader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain domain,
            final byte[] classfileBuffer) {
        if (!AdapterBytecode.matchesOptionalLoaderTarget(
                TARGET_INTERNAL_NAME, className, null, loader, classfileBuffer)) {
            return null;
        }
        try {
            final byte[] patched = patcher.patch(classfileBuffer);
            outcome.set(Outcome.PATCHED);
            return patched;
        } catch (MeshTriangulationHashPatcher.NotApplicable rejected) {
            outcome.record(Outcome.SHAPE_REJECTED, rejected.getMessage());
            return null;
        }
    }
}
