package dev.turboism.bootstrap.contributor.physics;

import dev.turboism.adapter.cubism.physics.PhysicsEditorHostProfile;
import dev.turboism.bootstrap.installer.physics.VerifiedPhysicsEditorHookInstaller;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.mapping.verification.HostArtifactDigest;

/** Declarative contributor for the verified Physics Settings editor hook. */
public final class PhysicsEditorHookContributor implements HookContributor {

    @Override
    public String id() {
        return "TURBOISM_PHYSICS_EDITOR_HOOK";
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
    public java.util.Set<String> runtimeHookIds() {
        return java.util.Set.of("physics-editor");
    }

    @Override
    public boolean admitted(final HookEnvironment environment) {
        return environment.hookRuntimeAdmitted();
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) throws Exception {
        final var runtime = environment.runtime().orElseThrow();
        final var host = environment.host().orElseThrow();
        final PhysicsEditorHostProfile profile = environment
                .hostProfile(
                        HostArtifactDigest.cached(host.artifact()),
                        PhysicsEditorHostProfile::forArtifact,
                        PhysicsEditorHostProfile::forReviewedVersion)
                .orElseThrow(() -> new IllegalStateException("Unsupported Physics Settings host artifact"));
        final VerifiedPhysicsEditorHookInstaller installer = new VerifiedPhysicsEditorHookInstaller(
                environment.instrumentation(),
                host.classLoader(),
                runtime.hostAccess().physicsEditorCoordinator(),
                profile,
                environment.loadedClasses());
        installer.install();
        return installer;
    }
}
