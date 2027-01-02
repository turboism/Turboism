package dev.turboism.bootstrap.contributor.physics;

import dev.turboism.adapter.cubism.optimization.physicsopen.PhysicsOpenTarget;
import dev.turboism.bootstrap.installer.physics.VerifiedPhysicsOpenInstaller;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.bootstrap.policy.NativeOptimizationPolicy;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import java.util.function.Predicate;

/**
 * Declarative contributor for the verified Physics Simulator open-path hook.
 *
 * <p>The hook is gated by the shared edit-mode acceleration preference, so it follows the same
 * operator switch as the rest of the physics family and carries its own validation override for
 * isolated harness runs.</p>
 */
public final class PhysicsOpenHookContributor implements HookContributor {

    /** Launch gate: the shared preference, unless a validation run forces this hook. */
    private static final Predicate<HookEnvironment> GATE = NativeOptimizationPolicy.overridden(
            PhysicsOpenTarget.VALIDATION_PROPERTY, NativeOptimizationPolicy::warpDeformEditAccelerationEnabled);

    /** Refusal evidence reported when the resolved host has no reviewed open-path contract. */
    private static final String REFUSED_MESSAGE = "Unsupported Physics Simulator open-path host artifact";

    @Override
    public String id() {
        return PhysicsOpenTarget.HOOK_ID;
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
    public boolean admitted(final HookEnvironment environment) {
        return environment.hookRuntimeAdmitted() && GATE.test(environment);
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) throws Exception {
        final var host = environment.host().orElseThrow();
        final PhysicsOpenTarget target = environment
                .hostProfile(
                        HostArtifactDigestCache.cached(host.artifact()),
                        PhysicsOpenTarget::of,
                        PhysicsOpenTarget::forReviewedVersion)
                .orElseThrow(() -> new IllegalStateException(REFUSED_MESSAGE));
        final VerifiedPhysicsOpenInstaller installer = new VerifiedPhysicsOpenInstaller(
                environment.instrumentation(),
                host.classLoader(),
                host.artifact(),
                target,
                environment.loadedClasses());
        installer.install();
        return installer;
    }
}
