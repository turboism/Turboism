package dev.turboism.bootstrap.installer;

import dev.turboism.adapter.cubism.bytecode.ui.HostDefaultsReadyMethodTransformer;
import dev.turboism.adapter.ui.OffCanvasBackgroundHostAccess;
import dev.turboism.bootstrap.HookInstallSession;
import dev.turboism.bootstrap.LoadedClassIndex;
import dev.turboism.bootstrap.VerifiedHookInstallerSupport;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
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
public final class VerifiedHostDefaultsReadyHookInstaller implements AutoCloseable {

    private final HostDefaultsReadyMethodTransformer transformer;
    private final HookInstallSession session;

    /**
     * Creates a new {@code VerifiedHostDefaultsReadyHookInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param hostArtifact the hostArtifact
     * @param hostClassLoader the hostClassLoader
     * @param loadedClasses the loadedClasses
     * @throws java.io.IOException if the operation fails
     */
    public VerifiedHostDefaultsReadyHookInstaller(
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

    /**
     * Creates a new {@code VerifiedHostDefaultsReadyHookInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param hostArtifact the hostArtifact
     * @param hostClassLoader the hostClassLoader
     * @param targets the targets
     * @param loadedClasses the loadedClasses
     */
    public VerifiedHostDefaultsReadyHookInstaller(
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
        final HostArtifactDigest digest = HostArtifactDigestCache.cached(hostArtifact);
        final String version = ReviewedHostArtifacts.cubismVersionOf(digest)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Unsupported Cubism artifact for host defaults-ready hook (expected an exact reviewed artifact; got size="
                                + digest.size() + " sha256=" + digest.sha256() + ")"));
        return OffCanvasBackgroundHostAccess.defaultsReadyTargets(version);
    }

    /**
     * Installs the transformer and retransforms any already-loaded theme setup classes.
     * @throws Exception if the operation fails
     */
    public void install() throws Exception {
        session.install();
    }

    /**
     * Returns the number of target class definitions transformed by this installer.
     *
     * @return the result
     */
    public int matches() {
        return transformer.matches();
    }

    @Override
    public void close() {
        session.close();
    }
}
