package dev.turboism.bootstrap.installer;

import dev.turboism.adapter.cubism.bytecode.externalapp.ExternalAppCallbackMethodTransformer;
import dev.turboism.adapter.cubism.externalapp.ExternalAppCallbackHookTarget;
import dev.turboism.bootstrap.HookInstallSession;
import dev.turboism.bootstrap.LoadedClassIndex;
import dev.turboism.bootstrap.VerifiedHookInstallerSupport;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import java.io.IOException;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Owns the exact-reviewed external-application {@code SET_CALLBACK} guard bytecode hook and its
 * reversible {@link HookInstallSession} lifecycle.
 *
 * <p>Resolves the target WebSocket server class and {@code SET_CALLBACK} method exclusively from
 * {@link ExternalAppCallbackHookTarget#of(HostArtifactDigest)}, weaves {@code SET_CALLBACK} entry
 * to route incoming host callbacks through {@code ExternalAppCallbackBridge.interceptSetCallback},
 * retransforms the target class if already loaded, and restores the original class bytecode when
 * closed.</p>
 */
public final class VerifiedExternalAppCallbackHookInstaller implements AutoCloseable {

    private final ExternalAppCallbackMethodTransformer transformer;
    private final HookInstallSession session;

    /**
     * Creates a new {@code VerifiedExternalAppCallbackHookInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param hostArtifact the hostArtifact
     * @param hostClassLoader the hostClassLoader
     * @param loadedClasses the loadedClasses
     * @throws java.io.IOException if the operation fails
     */
    public VerifiedExternalAppCallbackHookInstaller(
            final Instrumentation instrumentation,
            final Path hostArtifact,
            final ClassLoader hostClassLoader,
            final LoadedClassIndex loadedClasses)
            throws IOException {
        this(
                instrumentation,
                Objects.requireNonNull(hostArtifact, "hostArtifact"),
                hostClassLoader,
                resolveTargetForExactArtifact(hostArtifact),
                loadedClasses);
    }

    /**
     * Creates a new {@code VerifiedExternalAppCallbackHookInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param hostArtifact the hostArtifact
     * @param hostClassLoader the hostClassLoader
     * @param target the target
     * @param loadedClasses the loadedClasses
     */
    public VerifiedExternalAppCallbackHookInstaller(
            final Instrumentation instrumentation,
            final Path hostArtifact,
            final ClassLoader hostClassLoader,
            final ExternalAppCallbackHookTarget target,
            final LoadedClassIndex loadedClasses) {
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        Objects.requireNonNull(target, "target");
        this.transformer = new ExternalAppCallbackMethodTransformer(target, hostClassLoader, hostArtifact);
        final List<String> targetClassNames = target.targetClasses().stream()
                .map(VerifiedHookInstallerSupport::toBinaryName)
                .toList();
        this.session = HookInstallSession.builder(instrumentation, hostClassLoader, targetClassNames)
                .loadedClasses(loadedClasses)
                .transformer(transformer)
                .restorePolicy(HookInstallSession.RestorePolicy.ALWAYS)
                .retransformUnavailableMessage("External-application callback guard retransformation is unavailable.")
                .installFailureMessage("External-application callback guard hook installation failed.")
                .restoreFailureMessage("External-application callback guard hook restoration failed.")
                .build();
    }

    private static ExternalAppCallbackHookTarget resolveTargetForExactArtifact(final Path hostArtifact)
            throws IOException {
        final HostArtifactDigest digest = HostArtifactDigestCache.cached(hostArtifact);
        return ExternalAppCallbackHookTarget.of(digest)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Unsupported Cubism artifact for external-application callback guard hook"
                                + " (expected an exact reviewed 5.1.00+ artifact; got size="
                                + digest.size()
                                + " sha256="
                                + digest.sha256()
                                + ")"));
    }

    /**
     * Installs the transformer and retransforms the WebSocket server class if already loaded.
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
