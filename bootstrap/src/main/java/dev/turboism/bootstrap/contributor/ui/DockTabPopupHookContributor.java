package dev.turboism.bootstrap.contributor.ui;

import dev.turboism.bootstrap.installer.ui.VerifiedDockTabPopupHookInstaller;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.mapping.verification.SliceRegistry;

/** Declarative contributor for the verified dock-tab popup hook. */
public final class DockTabPopupHookContributor implements HookContributor {

    @Override
    public String id() {
        return "TURBOISM_DOCK_TAB_POPUP_HOOK";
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
                    .ifPresent(
                            runtime -> runtime.info("bootstrap", "Turboism dock-tab popup hook skipped in safe mode"));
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
        final VerifiedDockTabPopupHookInstaller installer = new VerifiedDockTabPopupHookInstaller(
                environment.instrumentation(),
                resolver.verifiedSelector("cubism.ui-panel.dock-tab-popup.operation"),
                resolver.verifiedSelector("cubism.ui-panel.dock-tab-popup.palette-field"),
                resolver.verifiedSelector("cubism.ui-panel.dock-tab-popup.menu-append"),
                host.classLoader(),
                environment.loadedClasses());
        installer.install();
        return installer;
    }
}
