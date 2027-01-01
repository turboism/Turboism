package dev.turboism.bootstrap.installer;

import dev.turboism.adapter.cubism.bytecode.ow.OwPreviewCameraScaleMethodTransformer;
import dev.turboism.adapter.cubism.editor.ow.OwPreviewCameraScaleCallbackBridge;
import dev.turboism.adapter.cubism.editor.ow.OwPreviewCameraScaleHookTarget;
import dev.turboism.bootstrap.HookInstallSession;
import dev.turboism.bootstrap.LoadedClassIndex;
import dev.turboism.bootstrap.VerifiedHookInstallerSupport;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import dev.turboism.sdk.plugin.Registration;
import java.io.IOException;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Owns the exact-reviewed {@code OWPreviewWidget#setOnCameraScaleChanged} callback guard bytecode
 * hook, its loader-neutral {@link OwPreviewCameraScaleCallbackBridge} host slot lease, and its
 * reversible {@link HookInstallSession} lifecycle.
 *
 * <p>Resolves the target preview widget class and {@code setOnCameraScaleChanged} method
 * exclusively from {@link OwPreviewCameraScaleHookTarget#of(HostArtifactDigest)}, publishes the
 * loader-neutral callback slot, weaves method entry to route incoming host callbacks through the
 * slot, retransforms the target class if already loaded, and restores original bytecode and removes
 * the host slot when closed.</p>
 */
public final class VerifiedOwPreviewCallbackHookInstaller implements AutoCloseable {

    private final OwPreviewCameraScaleMethodTransformer transformer;
    private final HookInstallSession session;
    private final AtomicReference<Registration> bridgeRegistration = new AtomicReference<>();

    /**
     * Creates a new {@code VerifiedOwPreviewCallbackHookInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param hostArtifact the hostArtifact
     * @param hostClassLoader the hostClassLoader
     * @param loadedClasses the loadedClasses
     * @throws java.io.IOException if the operation fails
     */
    public VerifiedOwPreviewCallbackHookInstaller(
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
     * Creates a new {@code VerifiedOwPreviewCallbackHookInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param hostArtifact the hostArtifact
     * @param hostClassLoader the hostClassLoader
     * @param target the target
     * @param loadedClasses the loadedClasses
     */
    public VerifiedOwPreviewCallbackHookInstaller(
            final Instrumentation instrumentation,
            final Path hostArtifact,
            final ClassLoader hostClassLoader,
            final OwPreviewCameraScaleHookTarget target,
            final LoadedClassIndex loadedClasses) {
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        Objects.requireNonNull(target, "target");
        this.transformer = new OwPreviewCameraScaleMethodTransformer(target, hostClassLoader, hostArtifact);
        final List<String> targetClassNames = target.targetClasses().stream()
                .map(VerifiedHookInstallerSupport::toBinaryName)
                .toList();
        this.session = HookInstallSession.builder(instrumentation, hostClassLoader, targetClassNames)
                .loadedClasses(loadedClasses)
                .transformer(transformer)
                .bridge(this::installBridgeSlot, this::uninstallBridgeSlot)
                .restorePolicy(HookInstallSession.RestorePolicy.ALWAYS)
                .retransformUnavailableMessage("OW Preview callback guard retransformation is unavailable.")
                .installFailureMessage("OW Preview callback guard hook installation failed.")
                .restoreFailureMessage("OW Preview callback guard hook restoration failed.")
                .build();
    }

    private void installBridgeSlot() {
        final Registration registration = OwPreviewCameraScaleCallbackBridge.install();
        final Registration previous = bridgeRegistration.getAndSet(registration);
        if (previous != null) {
            previous.close();
        }
    }

    private void uninstallBridgeSlot() {
        final Registration registration = bridgeRegistration.getAndSet(null);
        if (registration != null) {
            registration.close();
        }
    }

    private static OwPreviewCameraScaleHookTarget resolveTargetForExactArtifact(final Path hostArtifact)
            throws IOException {
        final HostArtifactDigest digest = HostArtifactDigestCache.cached(hostArtifact);
        return OwPreviewCameraScaleHookTarget.of(digest)
                .orElseThrow(() ->
                        new IllegalArgumentException("Unsupported Cubism artifact for OW Preview callback guard hook"
                                + " (expected an exact reviewed 5.2.03+ artifact; got size="
                                + digest.size()
                                + " sha256="
                                + digest.sha256()
                                + ")"));
    }

    /**
     * Installs the transformer and retransforms {@code OWPreviewWidget} if already loaded.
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
