package dev.turboism.bootstrap.contributor.ui;

import dev.turboism.bootstrap.installer.ui.CanvasOverlayHookInstaller;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;

/** Declarative contributor for the host canvas overlay rendering and pointer/cancel hooks. */
public final class CanvasOverlayHookContributor implements HookContributor {

    @Override
    public String id() {
        return "TURBOISM_CANVAS_OVERLAY_HOOK";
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
    public boolean admitted(final HookEnvironment environment) {
        return environment.hookRuntimeAdmitted();
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) throws Exception {
        final var runtime = environment.runtime().orElseThrow();
        final var resolver = runtime.hostAccess().canvasOverlayResolver().orElseThrow();
        final var hostArtifact = environment.host().map(host -> host.artifact()).orElse(null);
        return new CanvasOverlayHookInstaller(environment.instrumentation())
                .install(
                        resolver.hostClassLoader(),
                        hostArtifact,
                        resolver.verifiedSelector(CanvasOverlayHookInstaller.UPDATE_SCENE_ALIAS),
                        resolver.verifiedSelector(CanvasOverlayHookInstaller.KEY_PRESSED_ALIAS),
                        resolver.verifiedSelector(CanvasOverlayHookInstaller.MOUSE_ACTION_ALIAS));
    }
}
