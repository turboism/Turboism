package dev.turboism.bootstrap.contributor.modeling;

import dev.turboism.adapter.cubism.partstree.PartsTreeCustomObjectHookInstaller;
import dev.turboism.adapter.cubism.partstree.PartsTreeCustomObjectHostProfile;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import java.util.Set;

/**
 * Declarative contributor installing the Parts palette custom-object tree injection hook.
 */
public final class PartsTreeCustomObjectHookContributor implements HookContributor {

    @Override
    public String id() {
        return "TURBOISM_PARTS_TREE_CUSTOM_OBJECT_HOOK";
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
        return Set.of("parts-tree-custom-objects");
    }

    @Override
    public boolean admitted(final HookEnvironment environment) {
        return environment.hookRuntimeAdmitted();
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) throws Exception {
        final var runtime = environment.runtime().orElseThrow();
        final var host = environment.host().orElseThrow();
        final PartsTreeCustomObjectHostProfile profile = PartsTreeCustomObjectHostProfile.forArtifact(
                        HostArtifactDigestCache.cached(host.artifact()))
                .orElseGet(PartsTreeCustomObjectHostProfile::defaultProfile);
        final PartsTreeCustomObjectHookInstaller installer = new PartsTreeCustomObjectHookInstaller(
                environment.instrumentation(),
                host.classLoader(),
                runtime.hostAccess().partsTreeCustomObjects(),
                profile);
        installer.install();
        return installer;
    }
}
