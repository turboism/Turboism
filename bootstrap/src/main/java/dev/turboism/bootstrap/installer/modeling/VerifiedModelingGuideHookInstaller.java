package dev.turboism.bootstrap.installer.modeling;

import dev.turboism.adapter.cubism.guide.ModelingGuideHostProfile;
import dev.turboism.adapter.cubism.guide.ModelingGuideNativeMethodTransformer;
import dev.turboism.adapter.cubism.guide.NativeModelingGuideBridge;
import dev.turboism.adapter.cubism.guide.RuntimeModelingGuideState;
import dev.turboism.bootstrap.weave.HookInstallSession;
import dev.turboism.bootstrap.weave.LoadedClassIndex;
import dev.turboism.bootstrap.weave.VerifiedHookInstallerSupport;
import java.lang.instrument.Instrumentation;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/** Owns the exact modeling-guide transformer and its reversible bridge lifecycle. */
public final class VerifiedModelingGuideHookInstaller implements AutoCloseable {

    private final ModelingGuideNativeMethodTransformer transformer;
    private final HookInstallSession session;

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
        this.session = HookInstallSession.builder(instrumentation, hostClassLoader, targets)
                .loadedClasses(loadedClasses)
                .transformer(transformer)
                .bridge(
                        () -> NativeModelingGuideBridge.install(profile, RuntimeModelingGuideState.shared()),
                        NativeModelingGuideBridge::uninstall)
                .restorePolicy(HookInstallSession.RestorePolicy.ALWAYS)
                .retransformUnavailableMessage("Modeling guide retransformation is unavailable")
                .installFailureMessage("Modeling guide hook installation failed")
                .restoreFailureMessage("Modeling guide hook restoration failed")
                .build();
    }

    /** Installs the bridge, registers the transformer, and retransforms loaded targets. */
    public void install() {
        session.installWrapped();
        final ModelingGuideNativeMethodTransformer.Outcome current = transformer.outcome();
        if (current == ModelingGuideNativeMethodTransformer.Outcome.METHOD_SHAPE_MISMATCH
                || current == ModelingGuideNativeMethodTransformer.Outcome.LOADER_MISMATCH
                || current == ModelingGuideNativeMethodTransformer.Outcome.ARTIFACT_MISMATCH
                || current == ModelingGuideNativeMethodTransformer.Outcome.TRANSFORMATION_FAILED) {
            try {
                session.close();
            } catch (RuntimeException ignored) {
                // Report the transform refusal, not cleanup noise.
            }
            throw new IllegalStateException("Modeling guide target shape was refused: " + current);
        }
    }

    @Override
    public void close() {
        transformer.deactivate();
        session.close();
    }
}
