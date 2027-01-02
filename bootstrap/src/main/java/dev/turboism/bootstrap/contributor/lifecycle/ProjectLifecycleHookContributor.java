package dev.turboism.bootstrap.contributor.lifecycle;

import dev.turboism.adapter.cubism.lifecycle.ProjectLifecycleHostProfile;
import dev.turboism.bootstrap.installer.lifecycle.VerifiedProjectLifecycleHookInstaller;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.mapping.verification.HostArtifactDigest;

/** Declarative contributor for the verified project lifecycle hook. */
public final class ProjectLifecycleHookContributor implements HookContributor {

    @Override
    public String id() {
        return "TURBOISM_PROJECT_LIFECYCLE_HOOK";
    }

    @Override
    public Phase phase() {
        return Phase.RUNTIME_STARTED;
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
        final var runtime = environment.runtime().orElseThrow();
        final var host = environment.host().orElseThrow();
        final var profile = environment
                .hostProfile(
                        HostArtifactDigest.cached(host.artifact()),
                        ProjectLifecycleHostProfile::forArtifact,
                        ProjectLifecycleHostProfile::forReviewedVersion)
                .orElseThrow(() -> new IllegalStateException("Unsupported project lifecycle host artifact"));
        final VerifiedProjectLifecycleHookInstaller installer = new VerifiedProjectLifecycleHookInstaller(
                environment.instrumentation(),
                host.classLoader(),
                profile,
                runtime.hostAccess().projectFileLifecycle(),
                runtime.hostAccess().editorLifecycleEvents(),
                environment.loadedClasses());
        installer.install();
        runtime.info("bootstrap", id() + " installation=COMPLETE");
        return installer;
    }
}
