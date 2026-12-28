package dev.turboism.adapter.cubism.optimization.triangulation;

import dev.turboism.adapter.cubism.optimization.ModuleClassFileTransformer;
import dev.turboism.adapter.cubism.optimization.OptimizationMeshHostNames;
import dev.turboism.adapter.cubism.optimization.TransformOutcome;
import dev.turboism.core.runtime.work.FatalErrors;
import java.security.ProtectionDomain;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Exact-selector transformer for indexed edge queries, membership fusion and fresh-edge searches.
 *
 * <p>Each of the two targets has an independent shape gate. Unknown bytes remain untouched.
 * Fusion calls the original add method and does not require an indexed TriangleList, so either
 * transformation can safely decline independently. Both outcomes are exposed separately;
 * success of one must not be reported as success of another. Fresh-edge search elimination
 * additionally checks the actual loaded equality semantics at runtime.</p>
 *
 * <p>Only initial definitions are eligible. The installer declines if either target was already
 * loaded, and redefinition callbacks are ignored. The query patch retains its native scan
 * fallback; membership fusion retains the original contains/add branch when debug is enabled.</p>
 */
public final class TriangulationEdgeIndexTransformer implements ModuleClassFileTransformer {

    /** Internal name of the reviewed host class; nothing else is eligible. */
    static final String TARGET_INTERNAL_NAME = "com/live2d/graphics3d/editableMesh/triangulation/TriangleList";
    /** Binary name used for already-loaded detection. */
    static final String TARGET_CLASS_NAME = "com.live2d.graphics3d.editableMesh.triangulation.TriangleList";

    static final String MEMBERSHIP_INTERNAL_NAME = OptimizationMeshHostNames.MEMBERSHIP_INTERNAL_NAME;
    static final String MEMBERSHIP_CLASS_NAME = MEMBERSHIP_INTERNAL_NAME.replace('/', '.');
    /** What the transformer concluded, for diagnostics and tests. */
    public enum Outcome {
        /** The target has not been defined yet. */
        NONE,
        /** The target was defined with reviewed bytes and was patched. */
        PATCHED,
        /** The target was defined but its body differs from the reviewed shape. */
        SHAPE_MISMATCH,
        /** The target was defined with a reviewed digest but an unexpected shape. */
        SHAPE_REJECTED
    }

    private final Consumer<String> membershipReceipt;
    private final TriangulationDefinitionLifecycle lifecycle;
    private final TriangulationEdgeIndexPatcher patcher = new TriangulationEdgeIndexPatcher();
    private final TransformOutcome<Outcome> outcome = new TransformOutcome<>(Outcome.NONE);
    private final TransformOutcome<Outcome> membershipOutcome = new TransformOutcome<>(Outcome.NONE);
    private final TransformOutcome<Outcome> freshEdgeOutcome = new TransformOutcome<>(Outcome.NONE);
    private final TransformOutcome<Outcome> lazyEdgeOutcome = new TransformOutcome<>(Outcome.NONE);
    private final TransformOutcome<Outcome> builderOutcome = new TransformOutcome<>(Outcome.NONE);

    /** Creates a new {@code TriangulationEdgeIndexTransformer} instance. */
    public TriangulationEdgeIndexTransformer() {
        this(ignored -> {});
    }

    TriangulationEdgeIndexTransformer(final Consumer<String> membershipReceipt) {
        this(membershipReceipt, null);
    }

    TriangulationEdgeIndexTransformer(
            final Consumer<String> receipt, final TriangulationDefinitionLifecycle lifecycle) {
        this.membershipReceipt = Objects.requireNonNull(receipt, "receipt");
        this.lifecycle = lifecycle;
    }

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

    /**
     * Outcome for the membership caller, independent of the edge-query transformation.
     *
     * @return the membership outcome
     */
    public Outcome membershipOutcome() {
        return membershipOutcome.outcome();
    }

    /**
     * Rejection detail for the membership caller, or empty when no rejection was observed.
     *
     * @return the membership diagnostic
     */
    public String membershipDiagnostic() {
        return membershipOutcome.diagnostic();
    }

    /**
     * Outcome for fresh-edge search elimination, separate from membership fusion.
     *
     * @return the fresh edge outcome
     */
    public Outcome freshEdgeOutcome() {
        return freshEdgeOutcome.outcome();
    }

    /**
     * Rejection detail for the fresh-edge caller.
     *
     * @return the fresh edge diagnostic
     */
    public String freshEdgeDiagnostic() {
        return freshEdgeOutcome.diagnostic();
    }

    /**
     * Outcome for guarded temporary-edge construction, independent of the older stages.
     *
     * @return the lazy edge outcome
     */
    public Outcome lazyEdgeOutcome() {
        return lazyEdgeOutcome.outcome();
    }

    /**
     * Why the guarded construction weave declined; ordinary unsupported starts do not attempt it.
     *
     * @return the lazy edge diagnostic
     */
    public String lazyEdgeDiagnostic() {
        return lazyEdgeOutcome.diagnostic();
    }

    /**
     * Outcome for leased local edge-list construction, independent of indexed triangle queries.
     *
     * @return the builder outcome
     */
    public Outcome builderOutcome() {
        return builderOutcome.outcome();
    }

    /**
     * Why the local edge-list construction weave declined, or empty if it was not attempted.
     *
     * @return the builder diagnostic
     */
    public String builderDiagnostic() {
        return builderOutcome.diagnostic();
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader loader,
            final String name,
            final Class<?> redefined,
            final ProtectionDomain domain,
            final byte[] bytes) {
        return transform(loader, name, redefined, domain, bytes, module == null || !module.isNamed());
    }

    private byte[] transform(
            final ClassLoader loader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain domain,
            final byte[] classfileBuffer,
            final boolean unnamedModule) {
        if (classfileBuffer == null || classBeingRedefined != null) return null;
        if (MEMBERSHIP_INTERNAL_NAME.equals(className)) {
            byte[] patched = classfileBuffer;
            boolean freshPatched = false;
            boolean membershipPatched = false;
            boolean lazyPatched = false;
            try {
                patched = FreshTriangulationEdgePatcher.patch(classfileBuffer);
                freshEdgeOutcome.set(Outcome.PATCHED);
                freshPatched = true;
            } catch (RuntimeException rejected) {
                freshEdgeOutcome.record(Outcome.SHAPE_REJECTED, rejected.getMessage());
            }
            try {
                patched = TriangulationMembershipPatcher.patch(patched);
                membershipOutcome.set(Outcome.PATCHED);
                membershipPatched = true;
            } catch (RuntimeException rejected) {
                membershipOutcome.record(Outcome.SHAPE_REJECTED, rejected.getMessage());
            }
            if (lifecycle != null && freshPatched && membershipPatched) {
                try {
                    if (!unnamedModule) throw new IllegalArgumentException("named host module rejected");
                    patched = LazyTriangulationEdgePreparation.prepare(
                            patched, domain, loader, lifecycle, this::reportMembership);
                    lazyPatched = true;
                    lazyEdgeOutcome.set(Outcome.PATCHED);
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    lazyEdgeOutcome.record(
                            Outcome.SHAPE_REJECTED, failure.getClass().getSimpleName() + ":" + failure.getMessage());
                    reportMembership("TRIANGULATION_LAZY_EDGE_DECLINED reason=" + lazyEdgeOutcome.diagnostic());
                }
            }
            // Each receipt names one independent stage; the returned bytes are the single result.
            if (freshPatched) reportMembership("TRIANGULATION_FRESH_EDGE_PATCHED");
            if (membershipPatched) reportMembership("TRIANGULATION_MEMBERSHIP_PATCHED");
            if (lazyPatched) reportMembership("TRIANGULATION_LAZY_EDGE_PATCHED");
            if (lazyPatched) reportMembership("TRIANGULATION_ANGLE_GUARD_PATCHED");
            return freshPatched || membershipPatched ? patched : null;
        }
        if (!TARGET_INTERNAL_NAME.equals(className)) return null;
        try {
            byte[] patched = patcher.patch(classfileBuffer);
            if (lifecycle != null && unnamedModule && lifecycle.startupReason().equals("SUPPORTED_OWNED_PREMAIN")) {
                try {
                    patched = TriangleListEdgeBuilderPatcher.patch(patched);
                    builderOutcome.set(Outcome.PATCHED);
                    reportMembership("TRIANGULATION_LOCAL_BUILDER_PATCHED");
                } catch (IllegalArgumentException rejected) {
                    builderOutcome.record(Outcome.SHAPE_REJECTED, rejected.getMessage());
                    reportMembership("TRIANGULATION_LOCAL_BUILDER_DECLINED reason=" + rejected.getMessage());
                }
            }
            outcome.set(Outcome.PATCHED);
            return patched;
        } catch (TriangulationEdgeIndexPatcher.NotApplicable rejected) {
            outcome.record(Outcome.SHAPE_REJECTED, rejected.getMessage());
            return null;
        }
    }

    private void reportMembership(final String receipt) {
        try {
            membershipReceipt.accept(receipt);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            // Diagnostics must not discard an otherwise verified transformation.
        }
    }
}
