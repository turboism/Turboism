package dev.turboism.bootstrap.contributor.lifecycle;

import dev.turboism.adapter.cubism.lifecycle.ProjectLifecycleHostProfile;
import dev.turboism.bootstrap.installer.lifecycle.VerifiedProjectLifecycleHookInstaller;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import java.util.concurrent.atomic.AtomicReference;

/** Declarative contributor for the verified project lifecycle hook. */
public final class ProjectLifecycleHookContributor implements HookContributor {

    private final AtomicReference<VerifiedProjectLifecycleHookInstaller> activeInstaller = new AtomicReference<>();

    @Override
    public String id() {
        return "TURBOISM_PROJECT_LIFECYCLE_HOOK";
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
    public boolean defersWeave() {
        return true;
    }

    @Override
    public boolean closesOnProcessExit() {
        return true;
    }

    /**
     * Safe mode still loads plugins, so the document/model open-close and
     * editor-exit observations must keep flowing: they drive the plugin file
     * and exit lifecycle callbacks plus the session's document-close cleanup
     * and document-switch rebinding. Skipping them would leave stale
     * document-bound state and lifecycle callbacks that never fire.
     */
    @Override
    public boolean requiredInSafeMode() {
        return true;
    }

    @Override
    public boolean admitted(final HookEnvironment environment) {
        return environment.hookRuntimeAdmitted();
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) throws Exception {
        final var host = environment.host().orElseThrow();
        final var profile = environment
                .hostProfile(
                        HostArtifactDigestCache.cached(host.artifact()),
                        ProjectLifecycleHostProfile::forArtifact,
                        ProjectLifecycleHostProfile::forReviewedVersion)
                .orElseThrow(() -> new IllegalStateException("Unsupported project lifecycle host artifact"));
        final VerifiedProjectLifecycleHookInstaller installer = new VerifiedProjectLifecycleHookInstaller(
                environment.instrumentation(), host.classLoader(), profile, environment.loadedClasses());
        installer.install();
        activeInstaller.set(installer);
        return () -> {
            activeInstaller.compareAndSet(installer, null);
            installer.close();
        };
    }

    @Override
    public void bind(final HookEnvironment environment) {
        final VerifiedProjectLifecycleHookInstaller installer = activeInstaller.get();
        if (installer == null) {
            return;
        }
        final var runtime = environment.runtime().orElseThrow();
        installer.bind(
                runtime.hostAccess().projectFileLifecycle(),
                runtime.hostAccess().editorLifecycleEvents());
        runtime.info("bootstrap", id() + " installation=COMPLETE");
    }
}
