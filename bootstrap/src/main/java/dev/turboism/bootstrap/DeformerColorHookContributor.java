package dev.turboism.bootstrap;

import dev.turboism.adapter.cubism.deformer.DeformerColors;

final class DeformerColorHookContributor implements HookContributor {
    private static final String ID = "TURBOISM_DEFORMER_COLOR_HOOK";

    @Override
    public String id() {
        return ID;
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
