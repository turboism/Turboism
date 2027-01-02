package dev.turboism.bootstrap.contributor.ui;

import dev.turboism.bootstrap.installer.ui.VerifiedFloatingFrameDisposeHookInstaller;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.mapping.verification.SliceRegistry;

/** Declarative contributor for the verified floating-frame dispose hook. */
public final class FloatingFrameDisposeHookContributor implements HookContributor {

    @Override
    public String id() {
        return "TURBOISM_FLOATING_FRAME_DISPOSE_HOOK";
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
        if (!environment.hookRuntimeAdmitted()) {
            return false;
        }
        if (environment.safeMode()) {
            environment
                    .runtime()
                    .ifPresent(runtime ->
                            runtime.info("bootstrap", "Turboism floating-frame dispose hook skipped in safe mode"));
            return false;
        }
        return true;
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) throws Exception {
        final var host = environment.host().orElseThrow();
        final var resolver = environment.sliceResolver(
                SliceRegistry.EMBEDDED_PANEL.resolverFactory(),
                "cubism-" + environment.profile() + "-ui-embedded-panel.json",
                "ui-embedded-panel");
        final VerifiedFloatingFrameDisposeHookInstaller installer = new VerifiedFloatingFrameDisposeHookInstaller(
                environment.instrumentation(),
                resolver.verifiedSelector("cubism.ui-panel.palette-frame.raw-disposed"),
                host.classLoader(),
                environment.loadedClasses());
        installer.install();
        return installer;
    }

    @Override
    public void bind(final HookEnvironment environment) {
        environment
                .runtime()
                .ifPresent(runtime -> runtime.info("bootstrap", "Turboism floating-frame dispose hook installed"));
    }
}
