package dev.turboism.bootstrap.contributor.modeling;

import dev.turboism.adapter.cubism.deformer.DeformerColors;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;

/** Installs the deformer color bytecode hook during Cubism premain initialization. */
public final class DeformerColorHookContributor implements HookContributor {
    private static final String ID = "TURBOISM_DEFORMER_COLOR_HOOK";

    @Override
    public String id() {
        return ID;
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
        return environment.hookRuntimeAdmitted()
                && environment.instrumentation().isRetransformClassesSupported();
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) throws Exception {
        return DeformerColors.install(
                environment.instrumentation(), environment.host().orElseThrow().classLoader());
    }
}
