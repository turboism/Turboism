package dev.turboism.bootstrap.installer.modeling;

import dev.turboism.adapter.cubism.guide.ModelingGuideHostProfile;
import dev.turboism.adapter.cubism.guide.ModelingGuideNativeMethodTransformer;
import dev.turboism.adapter.cubism.guide.NativeModelingGuideBridge;
import dev.turboism.adapter.cubism.guide.RuntimeModelingGuideState;
import dev.turboism.bootstrap.weave.InstallContext;
import dev.turboism.bootstrap.weave.LoadedClassIndex;
import dev.turboism.bootstrap.weave.VerifiedHookInstallerSupport;
import dev.turboism.bootstrap.weave.VerifiedInstall;
import dev.turboism.bootstrap.weave.WeaveSpec;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/** Owns the exact modeling-guide transformer and its reversible bridge lifecycle. */
public final class VerifiedModelingGuideHookInstaller implements AutoCloseable {

    private final ModelingGuideNativeMethodTransformer transformer;
    private final WeaveSpec<String> spec;
    private final InstallContext context;
    private VerifiedInstall<String> handle;

    /**
     * Creates a new {@code VerifiedModelingGuideHookInstaller} instance.
     *
     * @param instrumentation the instrumentation
     * @param hostClassLoader the hostClassLoader
     * @param expectedArtifact the expectedArtifact
     * @param profile the profile
     * @param loadedClasses the loadedClasses
     */
    public VerifiedModelingGuideHookInstaller(
            final Instrumentation instrumentation,
            final ClassLoader hostClassLoader,
            final Path expectedArtifact,
            final ModelingGuideHostProfile profile,
            final LoadedClassIndex loadedClasses) {
        Objects.requireNonNull(instrumentation, "instrumentation");
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        Objects.requireNonNull(expectedArtifact, "expectedArtifact");
        Objects.requireNonNull(profile, "profile");
        this.transformer =
                new ModelingGuideNativeMethodTransformer(profile, hostClassLoader, expectedArtifact, ignored -> {});
        final List<String> targets = List.of(
                VerifiedHookInstallerSupport.toBinaryName(profile.guideOwner()),
                VerifiedHookInstallerSupport.toBinaryName(profile.snapOwner()),
                VerifiedHookInstallerSupport.toBinaryName(profile.dragDeltaOwner()),
                VerifiedHookInstallerSupport.toBinaryName(ModelingGuideHostProfile.settingsPanelClass()));
        this.spec = WeaveSpec.forLazyTargets(
                "cubism.modeling-guide",
                "Modeling guide",
                targets,
                () -> List.of(transformer),
                () -> NativeModelingGuideBridge.install(profile, RuntimeModelingGuideState.shared()),
                NativeModelingGuideBridge::uninstall,
                null,
                WeaveSpec.Options.builder()
                        .restorePolicy(WeaveSpec.RestorePolicy.ALWAYS)
                        .restoreObservedTargetsOnClose(true)
                        .lenientRemoval(true)
                        .checkModifiableOnRestore(false)
                        .retransformUnavailableMessage("Modeling guide retransformation is unavailable")
                        .restoreFailureMessage("Modeling guide hook restoration failed")
                        .build());
        this.context = InstallContext.withoutArtifact(instrumentation, hostClassLoader, loadedClasses);
    }

    /** Installs the bridge, registers the transformer, and retransforms loaded targets. */
    public synchronized void install() {
        if (handle == null) {
            try {
                final var attempt = VerifiedInstall.install(spec, context);
                if (attempt instanceof VerifiedInstall.Attempt.Installed<String> ok) {
                    handle = ok.hook();
                }
            } catch (Exception failure) {
                if (failure instanceof IllegalStateException ise
                        && "Modeling guide hook installation failed".equals(ise.getMessage())) {
                    throw ise;
                }
                throw new IllegalStateException("Modeling guide hook installation failed", failure);
            }
        }
        final ModelingGuideNativeMethodTransformer.Outcome current = transformer.outcome();
        if (current == ModelingGuideNativeMethodTransformer.Outcome.METHOD_SHAPE_MISMATCH
                || current == ModelingGuideNativeMethodTransformer.Outcome.LOADER_MISMATCH
                || current == ModelingGuideNativeMethodTransformer.Outcome.ARTIFACT_MISMATCH
                || current == ModelingGuideNativeMethodTransformer.Outcome.TRANSFORMATION_FAILED) {
            try {
                closeHandle();
            } catch (RuntimeException ignored) {
                // Report the transform refusal, not cleanup noise.
            }
            throw new IllegalStateException("Modeling guide target shape was refused: " + current);
        }
    }

    @Override
    public synchronized void close() {
        transformer.deactivate();
        closeHandle();
    }

    private void closeHandle() {
        final VerifiedInstall<String> toClose = handle;
        handle = null;
        if (toClose != null) {
            toClose.close();
        }
    }
}
