package dev.turboism.adapter.cubism.optimization.triangulation;

import dev.turboism.adapter.cubism.optimization.PremainTransformerInstaller;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Premain-only admission and lifecycle for the triangulation edge-index weave.
 *
 * <p>Declines installation when any target class is already loaded and removes the transformer on
 * {@link Installation#close()}.</p>
 */
public final class VerifiedTriangulationEdgeIndexInstaller {

    private static final String TARGET_CLASS_NAME = TriangulationEdgeIndexTransformer.TARGET_CLASS_NAME;
    private static final Set<String> TARGET_CLASS_NAMES =
            Set.of(TARGET_CLASS_NAME, TriangulationEdgeIndexTransformer.MEMBERSHIP_CLASS_NAME);
    private static final String DIAGNOSTIC_PREFIX = "TRIANGULATION_EDGE_INDEX";

    private VerifiedTriangulationEdgeIndexInstaller() {}

    /** Lifecycle outcome of one installation attempt. */
    public enum Status {
        INSTALLED,
        TARGET_ALREADY_LOADED,
        INSTALL_FAILED,
        CLOSED
    }

    /** Handle for an installation attempt; closing it detaches an installed transformer. */
    public static final class Installation implements AutoCloseable {
        private final PremainTransformerInstaller.Handle<TriangulationEdgeIndexTransformer> handle;

        private Installation(final PremainTransformerInstaller.Handle<TriangulationEdgeIndexTransformer> handle) {
            this.handle = handle;
        }

        /** Current lifecycle status; becomes {@link Status#CLOSED} after {@link #close()}. */
        public Status status() {
            return mapStatus(handle.status());
        }

        /** Outcome of the transform itself, which is only meaningful once the target was defined. */
        public TriangulationEdgeIndexTransformer.Outcome transformOutcome() {
            final TriangulationEdgeIndexTransformer transformer = handle.transformer();
            return transformer == null ? TriangulationEdgeIndexTransformer.Outcome.NONE : transformer.outcome();
        }

        /** Transformer diagnostic detail, or the empty string when none was installed. */
        public String diagnostic() {
            final TriangulationEdgeIndexTransformer transformer = handle.transformer();
            return transformer == null ? "" : transformer.diagnostic();
        }

        /** Independent outcome for the reviewed contains/add caller. */
        public TriangulationEdgeIndexTransformer.Outcome membershipTransformOutcome() {
            final TriangulationEdgeIndexTransformer transformer = handle.transformer();
            return transformer == null
                    ? TriangulationEdgeIndexTransformer.Outcome.NONE
                    : transformer.membershipOutcome();
        }

        /** Membership rejection detail, or empty when this installation has none. */
        public String membershipDiagnostic() {
            final TriangulationEdgeIndexTransformer transformer = handle.transformer();
            return transformer == null ? "" : transformer.membershipDiagnostic();
        }

        /** Independent outcome for fresh-edge failed-search elimination. */
        public TriangulationEdgeIndexTransformer.Outcome freshEdgeTransformOutcome() {
            final TriangulationEdgeIndexTransformer transformer = handle.transformer();
            return transformer == null
                    ? TriangulationEdgeIndexTransformer.Outcome.NONE
                    : transformer.freshEdgeOutcome();
        }

        /** Fresh-edge rejection detail. */
        public String freshEdgeDiagnostic() {
            final TriangulationEdgeIndexTransformer transformer = handle.transformer();
            return transformer == null ? "" : transformer.freshEdgeDiagnostic();
        }

        /** Outcome for temporary-edge construction; it is separate from every earlier stage. */
        public TriangulationEdgeIndexTransformer.Outcome lazyEdgeTransformOutcome() {
            final TriangulationEdgeIndexTransformer transformer = handle.transformer();
            return transformer == null ? TriangulationEdgeIndexTransformer.Outcome.NONE : transformer.lazyEdgeOutcome();
        }

        /** Lazy construction rejection detail, or empty when that stage was not attempted. */
        public String lazyEdgeDiagnostic() {
            final TriangulationEdgeIndexTransformer transformer = handle.transformer();
            return transformer == null ? "" : transformer.lazyEdgeDiagnostic();
        }

        @Override
        public void close() {
            handle.close();
        }
    }

    /**
     * Installs the weave for a JVM that is still starting.
     *
     * @param instrumentation premain instrumentation to register the transformer on
     * @param diagnostic receives one stable outcome code; exceptions are swallowed
     * @return installation handle distinguishing installed from declined
     */
    public static Installation install(final Instrumentation instrumentation, final Consumer<String> diagnostic) {
        return new Installation(PremainTransformerInstaller.install(
                instrumentation,
                TARGET_CLASS_NAMES,
                DIAGNOSTIC_PREFIX,
                () -> new TriangulationEdgeIndexTransformer(
                        code -> FatalErrors.reportSafely(diagnostic, code),
                        TriangulationDefinitionLifecycle.ownedBy(instrumentation)),
                diagnostic));
    }

    /** Exposes the transformer directly to tests without an {@link Instrumentation} instance. */
    public static byte[] transformForTesting(final byte[] classFileBuffer, final ProtectionDomain domain) {
        return new TriangulationEdgeIndexTransformer()
                .transform(null, TARGET_CLASS_NAME.replace('.', '/'), null, domain, classFileBuffer);
    }

    private static Status mapStatus(final PremainTransformerInstaller.LifecycleStatus status) {
        return switch (status) {
            case INSTALLED -> Status.INSTALLED;
            case TARGET_ALREADY_LOADED -> Status.TARGET_ALREADY_LOADED;
            case INSTALL_FAILED -> Status.INSTALL_FAILED;
            case CLOSED -> Status.CLOSED;
        };
    }
}
