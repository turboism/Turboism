package dev.turboism.bootstrap.installer.archive;

import dev.turboism.adapter.cubism.archive.DocumentArchiveHostProfile;
import dev.turboism.adapter.cubism.archive.DocumentFormatCheckTransformer;
import dev.turboism.bootstrap.HookInstallSession;
import dev.turboism.bootstrap.LoadedClassIndex;
import dev.turboism.bootstrap.VerifiedHookInstallerSupport;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Installs the verified {@link DocumentFormatCheckTransformer} for standalone {@code .tcmo3} and
 * {@code .tcan3} archive format recognition, binding the reviewed {@link DocumentArchiveHostProfile},
 * host {@link ClassLoader}, host artifact path, and diagnostic callback.
 *
 * <p>Install and close are idempotent; closing deactivates the transformer, removes it from
 * {@link Instrumentation}, and retransforms the host format-checker class back to its original
 * bytecode if loaded.</p>
 */
public final class VerifiedDocumentFormatCheckHookInstaller implements AutoCloseable {

    private final DocumentFormatCheckTransformer transformer;
    private final HookInstallSession session;

    /**
     * Creates a new {@code VerifiedDocumentFormatCheckHookInstaller} instance using default
     * {@link RuntimeDiagnostics} warning logging.
     *
     * @param instrumentation the JVM instrumentation handle
     * @param hostArtifact the verified Cubism host artifact path
     * @param hostClassLoader the Cubism host class loader
     * @param profile the reviewed document archive host profile
     * @param loadedClasses optional phase-scoped loaded-class snapshot
     */
    public VerifiedDocumentFormatCheckHookInstaller(
            final Instrumentation instrumentation,
            final Path hostArtifact,
            final ClassLoader hostClassLoader,
            final DocumentArchiveHostProfile profile,
            final LoadedClassIndex loadedClasses) {
        this(
                instrumentation,
                hostArtifact,
                hostClassLoader,
                profile,
                loadedClasses,
                message -> RuntimeDiagnostics.warn("document-archive", message));
    }

    /**
     * Creates a new {@code VerifiedDocumentFormatCheckHookInstaller} instance with an explicit
     * diagnostic callback.
     *
     * @param instrumentation the JVM instrumentation handle
     * @param hostArtifact the verified Cubism host artifact path
     * @param hostClassLoader the Cubism host class loader
     * @param profile the reviewed document archive host profile
     * @param loadedClasses optional phase-scoped loaded-class snapshot
     * @param diagnostic sink for transformer diagnostic messages
     */
    public VerifiedDocumentFormatCheckHookInstaller(
            final Instrumentation instrumentation,
            final Path hostArtifact,
            final ClassLoader hostClassLoader,
            final DocumentArchiveHostProfile profile,
            final LoadedClassIndex loadedClasses,
            final Consumer<String> diagnostic) {
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(hostArtifact, "hostArtifact");
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        final DocumentArchiveHostProfile reviewed = Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(diagnostic, "diagnostic");
        this.transformer = new DocumentFormatCheckTransformer(reviewed, hostClassLoader, hostArtifact, diagnostic);
        this.session = HookInstallSession.builder(
                        instrumentation,
                        hostClassLoader,
                        Set.of(VerifiedHookInstallerSupport.toBinaryName(reviewed.formatCheckOwner())))
                .loadedClasses(loadedClasses)
                .transformer(transformer)
                .bridge(() -> {}, transformer::deactivate)
                .restorePolicy(HookInstallSession.RestorePolicy.ALWAYS)
                .retransformUnavailableMessage("Document format-check hook retransformation is unavailable.")
                .installFailureMessage("Document format-check hook installation failed.")
                .restoreFailureMessage("Document format-check hook restoration failed.")
                .afterRetransform(retransformed -> RuntimeDiagnostics.debug(
                        "document-archive",
                        "Installed verified document format-check hook; retransformed=" + retransformed.size()))
                .build();
    }

    /**
     * Registers the transformer and retransforms the host format-check owner if already loaded.
     *
     * @throws Exception when retransformation is unavailable or installation fails
     */
    public void install() throws Exception {
        session.install();
    }

    @Override
    public void close() {
        transformer.deactivate();
        session.close();
    }
}
