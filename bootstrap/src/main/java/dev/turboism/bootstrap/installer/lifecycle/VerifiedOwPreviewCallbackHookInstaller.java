package dev.turboism.bootstrap.installer.lifecycle;

import dev.turboism.adapter.cubism.bytecode.ow.OwPreviewCameraScaleMethodTransformer;
import dev.turboism.adapter.cubism.editor.ow.OwPreviewCameraScaleCallbackBridge;
import dev.turboism.adapter.cubism.editor.ow.OwPreviewCameraScaleHookTarget;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.bootstrap.weave.LoadedClassIndex;
import dev.turboism.bootstrap.weave.VerifiedHookInstallerSupport;
import dev.turboism.bootstrap.weave.VerifiedInstall;
import dev.turboism.bootstrap.weave.WeaveSpec;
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
 * reversible {@link VerifiedInstall} lifecycle.
 *
 * <p>Resolves the target preview widget class and {@code setOnCameraScaleChanged} method
 * exclusively from {@link OwPreviewCameraScaleHookTarget#of(HostArtifactDigest)}, publishes the
 * loader-neutral callback slot, weaves method entry to route incoming host callbacks through the
 * slot, retransforms the target class if already loaded, and restores original bytecode and removes
 * the host slot when closed.</p>
 */
public final class VerifiedOwPreviewCallbackHookInstaller implements AutoCloseable {

    private final OwPreviewCameraScaleMethodTransformer transformer;
    private final WeaveSpec<String> spec;
    private final InstallContext context;
    private VerifiedInstall<String> handle;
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
        this.spec = WeaveSpec.forLazyTargets(
                "cubism.ow-preview-callback",
                "OW Preview callback guard",
                targetClassNames,
                () -> List.of(transformer),
                this::installBridgeSlot,
                this::uninstallBridgeSlot,
                null,
                WeaveSpec.Options.builder()
                        .restorePolicy(WeaveSpec.RestorePolicy.ALWAYS)
                        .restoreObservedTargetsOnClose(true)
                        .lenientRemoval(true)
                        .checkModifiableOnRestore(false)
                        .retransformUnavailableMessage("OW Preview callback guard retransformation is unavailable.")
                        .restoreFailureMessage("OW Preview callback guard hook restoration failed.")
                        .build());
        this.context = InstallContext.withoutArtifact(instrumentation, hostClassLoader, loadedClasses);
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
    public synchronized void install() throws Exception {
        if (handle != null) {
            return;
        }
        final var attempt = VerifiedInstall.install(spec, context);
        if (attempt instanceof VerifiedInstall.Attempt.Installed<String> ok) {
            handle = ok.hook();
        }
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
    public synchronized void close() {
        final VerifiedInstall<String> toClose = handle;
        handle = null;
        if (toClose != null) {
            toClose.close();
        }
    }
}
