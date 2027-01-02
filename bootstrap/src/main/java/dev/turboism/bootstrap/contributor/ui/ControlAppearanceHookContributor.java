package dev.turboism.bootstrap.contributor.ui;

import dev.turboism.bootstrap.installer.ui.VerifiedControlAppearanceHookInstaller;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.mapping.verification.SliceRegistry;

/** Declarative contributor for the verified control-appearance hook. */
public final class ControlAppearanceHookContributor implements HookContributor {

    /** Catalog slice key the control-appearance record is admitted under. */
    private static final String CONTROL_APPEARANCE_SLICE_ID = "ui-control-appearance";

    @Override
    public String id() {
        return "TURBOISM_CONTROL_APPEARANCE_HOOK";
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
        return java.util.Set.of("control-appearance");
    }

    @Override
    public boolean admitted(final HookEnvironment environment) {
        return environment.hookRuntimeAdmitted() && environment.sliceAdmitted(CONTROL_APPEARANCE_SLICE_ID);
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) throws Exception {
        final var runtime = environment.runtime().orElseThrow();
        final var host = environment.host().orElseThrow();
        final var resolver = environment.sliceResolver(
                SliceRegistry.CONTROL_APPEARANCE.resolverFactory(),
                "cubism-" + environment.profile() + "-ui-control-appearance.json",
                CONTROL_APPEARANCE_SLICE_ID);
        final long generation =
                runtime.hostAccess().paletteAppearanceCoordinator().hostGeneration();
        final VerifiedControlAppearanceHookInstaller installer =
                VerifiedControlAppearanceHookInstaller.fromVerifiedResolver(
                        environment.instrumentation(),
                        resolver,
                        generation,
                        runtime.hostAccess().paletteAppearanceCoordinator(),
                        environment.loadedClasses());
        installer.install();
        return installer;
    }
}
