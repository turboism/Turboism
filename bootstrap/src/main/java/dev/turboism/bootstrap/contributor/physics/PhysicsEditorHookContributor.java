package dev.turboism.bootstrap.contributor.physics;

import dev.turboism.adapter.cubism.physics.PhysicsEditorHostProfile;
import dev.turboism.bootstrap.installer.physics.VerifiedPhysicsEditorHookInstaller;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import java.util.concurrent.atomic.AtomicReference;

/** Declarative contributor for the verified Physics Settings editor hook. */
public final class PhysicsEditorHookContributor implements HookContributor {

    private final AtomicReference<VerifiedPhysicsEditorHookInstaller> activeInstaller = new AtomicReference<>();

    @Override
    public String id() {
        return "TURBOISM_PHYSICS_EDITOR_HOOK";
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
    public java.util.Set<String> runtimeHookIds() {
        return java.util.Set.of("physics-editor");
    }

    @Override
    public boolean admitted(final HookEnvironment environment) {
        return environment.hookRuntimeAdmitted();
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) throws Exception {
        final var host = environment.host().orElseThrow();
        final PhysicsEditorHostProfile profile = environment
                .hostProfile(
                        HostArtifactDigestCache.cached(host.artifact()),
                        PhysicsEditorHostProfile::forArtifact,
                        PhysicsEditorHostProfile::forReviewedVersion)
                .orElseThrow(() -> new IllegalStateException("Unsupported Physics Settings host artifact"));
        final VerifiedPhysicsEditorHookInstaller installer = new VerifiedPhysicsEditorHookInstaller(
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
        final VerifiedPhysicsEditorHookInstaller installer = activeInstaller.get();
        if (installer == null) {
            return;
        }
        final var runtime = environment.runtime().orElseThrow();
        installer.bind(runtime.hostAccess().physicsEditorCoordinator());
    }
}
