package dev.turboism.adapter.cubism.optimization.triangulation;

import dev.turboism.adapter.cubism.optimization.PremainTransformerInstaller;
import dev.turboism.adapter.cubism.optimization.TriangulationBindings;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Premain-only admission and lifecycle for the mesh triangulation hash fix.
 *
 * <p>Declines installation when the target class is already loaded and removes the transformer on
 * {@link Installation#close()}.</p>
 */
public final class VerifiedMeshTriangulationHashInstaller {

    private static final String TARGET_CLASS_NAME = TriangulationBindings.CLASS_TRIANGLE.replace('/', '.');
    private static final Set<String> TARGET_CLASS_NAMES = Set.of(TARGET_CLASS_NAME);
    private static final String DIAGNOSTIC_PREFIX = "MESH_TRIANGULATION_HASH";

    private VerifiedMeshTriangulationHashInstaller() {}

    /** Lifecycle outcome of one installation attempt. */
    public enum Status {
        INSTALLED,
        TARGET_ALREADY_LOADED,
        INSTALL_FAILED,
        CLOSED
    }

    /** Handle for an installation attempt; closing it detaches an installed transformer. */
    public static final class Installation implements AutoCloseable {
        private final PremainTransformerInstaller.Handle<MeshTriangulationHashTransformer> handle;

        private Installation(final PremainTransformerInstaller.Handle<MeshTriangulationHashTransformer> handle) {
            this.handle = handle;
        }

        /** Current lifecycle status; becomes {@link Status#CLOSED} after {@link #close()}. */
        public Status status() {
            return mapStatus(handle.status());
        }

        /** Outcome of the transform itself, which is only meaningful once the target was defined. */
        public MeshTriangulationHashTransformer.Outcome transformOutcome() {
            final MeshTriangulationHashTransformer transformer = handle.transformer();
            return transformer == null ? MeshTriangulationHashTransformer.Outcome.NONE : transformer.outcome();
        }

        /** Transformer diagnostic detail, or the empty string when none was installed. */
        public String diagnostic() {
            final MeshTriangulationHashTransformer transformer = handle.transformer();
            return transformer == null ? "" : transformer.diagnostic();
        }

        @Override
        public void close() {
            handle.close();
        }
    }

    /**
     * Installs the fix for a JVM that is still starting.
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
                MeshTriangulationHashTransformer::new,
                diagnostic));
    }

    /** Exposes the transformer directly to tests without an {@link Instrumentation} instance. */
    public static byte[] transformForTesting(final byte[] classFileBuffer, final ProtectionDomain domain) {
        return new MeshTriangulationHashTransformer()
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
