package dev.turboism.bootstrap.contributor.lifecycle;

import dev.turboism.adapter.cubism.externalapp.ExternalAppCallbackHookTarget;
import dev.turboism.bootstrap.installer.lifecycle.VerifiedExternalAppCallbackHookInstaller;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import java.io.IOException;
import java.nio.file.Path;

/**
 * Declarative {@link HookContributor.Phase#HOST_RESOLVED} contributor for the external-application
 * WebSocket {@code SET_CALLBACK} chain guard hook.
 *
 * <p>Admitted exclusively for exact reviewed Cubism 5.1.00+ artifacts where the external-app
 * WebSocket server class exists. Cubism 5.0.00–5.0.05 and unreviewed artifacts fail closed and are
 * skipped safely without installing a transformer.</p>
 */
public final class ExternalAppCallbackHookContributor implements HookContributor {

    static final String HOOK_ID = ExternalAppCallbackHookTarget.HOOK_ID;

    @Override
    public String id() {
        return "TURBOISM_EXTERNAL_APP_CALLBACK_HOOK";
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
            return ExternalAppCallbackHookTarget.of(HostArtifactDigestCache.cached(artifact))
                    .isPresent();
        } catch (final IOException unreadable) {
            return false;
        }
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) throws Exception {
        final var host = environment.host().orElseThrow();
        final VerifiedExternalAppCallbackHookInstaller installer = new VerifiedExternalAppCallbackHookInstaller(
                environment.instrumentation(), host.artifact(), host.classLoader(), environment.loadedClasses());
        installer.install();
        return installer;
    }
}
