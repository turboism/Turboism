package dev.turboism.bootstrap.contributor.modeling;

import dev.turboism.adapter.cubism.deformertree.DeformerTreeCustomObjectHookInstaller;
import dev.turboism.adapter.cubism.deformertree.DeformerTreeCustomObjectHostProfile;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import java.util.Set;

/**
 * Declarative contributor installing the Deformer palette custom-object tree injection hook.
 */
public final class DeformerTreeCustomObjectHookContributor implements HookContributor {

    @Override
    public String id() {
        return "TURBOISM_DEFORMER_TREE_CUSTOM_OBJECT_HOOK";
    }

    @Override
    public Phase phase() {
        return Phase.RUNTIME_STARTED;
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
    public Set<String> runtimeHookIds() {
        return Set.of("deformer-tree-custom-objects");
    }

    @Override
    public boolean admitted(final HookEnvironment environment) {
        return environment.hookRuntimeAdmitted();
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) throws Exception {
        final var runtime = environment.runtime().orElseThrow();
        final var host = environment.host().orElseThrow();
        final DeformerTreeCustomObjectHostProfile profile = DeformerTreeCustomObjectHostProfile.forArtifact(
                        HostArtifactDigestCache.cached(host.artifact()))
                .orElseGet(DeformerTreeCustomObjectHostProfile::defaultProfile);
        final DeformerTreeCustomObjectHookInstaller installer = new DeformerTreeCustomObjectHookInstaller(
                environment.instrumentation(),
                host.classLoader(),
                runtime.hostAccess().deformerTreeCustomObjects(),
                profile);
        installer.install();
        return installer;
    }
}
