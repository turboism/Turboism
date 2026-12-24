package dev.turboism.bootstrap;

import dev.turboism.adapter.cubism.bytecode.ui.HostDefaultsReadyMethodTransformer;
import dev.turboism.adapter.ui.OffCanvasBackgroundHostAccess;
import dev.turboism.mapping.verification.HostArtifactDigest;
import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import java.io.IOException;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Owns the exact-reviewed host defaults-ready bytecode hook and its reversible
 * {@link HookInstallSession} lifecycle.
 *
 * <p>Resolves target theme {@code setup()Z} methods exclusively from
 * {@link OffCanvasBackgroundHostAccess#defaultsReadyTargets(String)}, weaves their successful
 * return paths to signal {@code SwingFlatLafHostOperations.notifyHostDefaultsReady()},
 * retransforms any already-loaded theme class, and restores the original class bytecode when
 * closed.</p>
 */
final class VerifiedHostDefaultsReadyHookInstaller implements AutoCloseable {

    private final HostDefaultsReadyMethodTransformer transformer;
    private final HookInstallSession session;

    VerifiedHostDefaultsReadyHookInstaller(
            final Instrumentation instrumentation,
            final Path hostArtifact,
            final ClassLoader hostClassLoader,
            final LoadedClassIndex loadedClasses)
            throws IOException {
        this(
                instrumentation,
                Objects.requireNonNull(hostArtifact, "hostArtifact"),
                hostClassLoader,
                resolveTargetsForExactArtifact(hostArtifact),
                loadedClasses);
    }

    VerifiedHostDefaultsReadyHookInstaller(
            final Instrumentation instrumentation,
            final Path hostArtifact,
            final ClassLoader hostClassLoader,
            final List<OffCanvasBackgroundHostAccess.DefaultsReadyHookTarget> targets,
            final LoadedClassIndex loadedClasses) {
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        Objects.requireNonNull(targets, "targets");
        this.transformer = new HostDefaultsReadyMethodTransformer(targets, hostClassLoader, hostArtifact);
        final List<String> targetClassNames = targets.stream()
                .map(target -> VerifiedHookInstallerSupport.toBinaryName(target.ownerInternalName()))
                .toList();
        this.session = HookInstallSession.builder(instrumentation, hostClassLoader, targetClassNames)
                .loadedClasses(loadedClasses)
                .transformer(transformer)
                .restorePolicy(HookInstallSession.RestorePolicy.ALWAYS)
                .retransformUnavailableMessage("Host defaults-ready retransformation is unavailable.")
                .installFailureMessage("Host defaults-ready hook installation failed.")
                .restoreFailureMessage("Host defaults-ready hook restoration failed.")
                .build();
    }

    private static List<OffCanvasBackgroundHostAccess.DefaultsReadyHookTarget> resolveTargetsForExactArtifact(
            final Path hostArtifact) throws IOException {
        final HostArtifactDigest digest = HostArtifactDigest.cached(hostArtifact);
        final String version = ReviewedHostArtifacts.cubismVersionOf(digest)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Unsupported Cubism artifact for host defaults-ready hook (expected an exact reviewed artifact; got size="
                                + digest.size() + " sha256=" + digest.sha256() + ")"));
        return OffCanvasBackgroundHostAccess.defaultsReadyTargets(version);
    }

    /** Installs the transformer and retransforms any already-loaded theme setup classes. */
    void install() throws Exception {
        session.install();
    }

    /** Returns the number of target class definitions transformed by this installer. */
    int matches() {
        return transformer.matches();
    }

    @Override
    public void close() {
        session.close();
    }
}
