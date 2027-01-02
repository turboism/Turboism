package dev.turboism.bootstrap.contributor.ui;

import dev.turboism.bootstrap.installer.ui.VerifiedHostDefaultsReadyHookInstaller;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import java.io.IOException;
import java.nio.file.Path;

/**
 * Declarative {@link HookContributor.Phase#HOST_RESOLVED} contributor for the host defaults-ready
 * theme setup hook.
 *
 * <p>Installs before {@code KernelStartupSequence} launches {@code EarlyThemeAppearanceBootstrap}
 * so Cubism's dark/light theme {@code setup()Z} methods immediately notify
 * {@code SwingFlatLafHostOperations.notifyHostDefaultsReady()} upon successful completion.</p>
 */
public final class HostDefaultsReadyHookContributor implements HookContributor {

    /** Policy kill-switch identifier for this hook. */
    public static final String HOOK_ID = "cubism.ui.host-defaults-ready";

    @Override
    public String id() {
        return "TURBOISM_HOST_DEFAULTS_READY_HOOK";
    }

    @Override
    public Phase phase() {
        return Phase.HOST_RESOLVED;
    }

    @Override
    public boolean hasPrecaptureTargets() {
        return false;
    }

    @Override
    public String policyId() {
        return HOOK_ID;
    }

    @Override
    public boolean defersWeave() {
        return true;
    }

    @Override
    public boolean admitted(final HookEnvironment environment) {
        if (!environment.ordinaryReviewedRuntimeAdmitted()
                || environment.host().isEmpty()
                || environment.instrumentation() == null
                || !environment.instrumentation().isRetransformClassesSupported()) {
            return false;
        }
        final Path artifact = environment.host().orElseThrow().artifact();
        try {
            return ReviewedHostArtifacts.cubismVersionOf(HostArtifactDigestCache.cached(artifact))
                    .isPresent();
        } catch (final IOException unreadable) {
            return false;
        }
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) throws Exception {
        final var host = environment.host().orElseThrow();
        final VerifiedHostDefaultsReadyHookInstaller installer = new VerifiedHostDefaultsReadyHookInstaller(
                environment.instrumentation(), host.artifact(), host.classLoader(), environment.loadedClasses());
        installer.install();
        return installer;
    }
}
