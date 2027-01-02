package dev.turboism.bootstrap.contributor.modeling;

import dev.turboism.adapter.cubism.mirror.MirrorSyncHookInstaller;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import java.util.Set;

/**
 * Declarative contributor installing the real-time bidirectional Mirror Relation hook.
 */
public final class MirrorSyncHookContributor implements HookContributor {

    @Override
    public String id() {
        return "TURBOISM_OBJECT_MIRROR_RELATION_HOOK";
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
        return Set.of("object-mirror-relations");
    }

    @Override
    public boolean admitted(final HookEnvironment environment) {
        return environment.hookRuntimeAdmitted();
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) throws Exception {
        final var runtime = environment.runtime().orElseThrow();
        final var host = environment.host().orElseThrow();
        final MirrorSyncHookInstaller installer = new MirrorSyncHookInstaller(
                environment.instrumentation(),
                host.classLoader(),
                runtime.hostAccess().mirrorRelations());
        installer.install();
        return installer;
    }
}
