package dev.turboism.bootstrap.contributor.ui;

import dev.turboism.bootstrap.installer.ui.VerifiedControlAppearanceHookInstaller;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.mapping.verification.SliceRegistry;
import java.util.concurrent.atomic.AtomicReference;

/** Declarative contributor for the verified control-appearance hook. */
public final class ControlAppearanceHookContributor implements HookContributor {

    /** Catalog slice key the control-appearance record is admitted under. */
    private static final String CONTROL_APPEARANCE_SLICE_ID = "ui-control-appearance";

    private final AtomicReference<VerifiedControlAppearanceHookInstaller> activeInstaller = new AtomicReference<>();

    @Override
    public String id() {
        return "TURBOISM_CONTROL_APPEARANCE_HOOK";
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
        return java.util.Set.of("control-appearance");
    }

    @Override
    public boolean admitted(final HookEnvironment environment) {
        return environment.hookRuntimeAdmitted() && environment.sliceAdmitted(CONTROL_APPEARANCE_SLICE_ID);
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) throws Exception {
        final var resolver = environment.sliceResolver(
                SliceRegistry.CONTROL_APPEARANCE.resolverFactory(),
                "cubism-" + environment.profile() + "-ui-control-appearance.json",
                CONTROL_APPEARANCE_SLICE_ID);
        final VerifiedControlAppearanceHookInstaller installer =
                VerifiedControlAppearanceHookInstaller.fromVerifiedResolverForEarlyInstall(
                        environment.instrumentation(), resolver, environment.loadedClasses());
        installer.install();
        activeInstaller.set(installer);
        return () -> {
            activeInstaller.compareAndSet(installer, null);
            installer.close();
        };
    }

    @Override
    public void bind(final HookEnvironment environment) {
        final VerifiedControlAppearanceHookInstaller installer = activeInstaller.get();
        if (installer == null) {
            return;
        }
        final var runtime = environment.runtime().orElseThrow();
        final var coordinator = runtime.hostAccess().paletteAppearanceCoordinator();
        installer.bind(coordinator.hostGeneration(), coordinator);
    }
}
