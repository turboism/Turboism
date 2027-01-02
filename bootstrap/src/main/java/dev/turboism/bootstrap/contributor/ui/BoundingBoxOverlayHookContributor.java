package dev.turboism.bootstrap.contributor.ui;

import dev.turboism.bootstrap.installer.ui.BoundingBoxOverlayButtonHookInstaller;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;

/** Declarative contributor for the bounding-box overlay button hook. */
public final class BoundingBoxOverlayHookContributor implements HookContributor {

    @Override
    public String id() {
        return "TURBOISM_BOUNDING_BOX_OVERLAY_HOOK";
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
        final var resolver = runtime.hostAccess().boundingBoxOverlayResolver().orElseThrow();
        final var hostArtifact = environment.host().map(host -> host.artifact()).orElse(null);
        return new BoundingBoxOverlayButtonHookInstaller(environment.instrumentation())
                .install(
                        resolver.hostClassLoader(),
                        hostArtifact,
                        resolver.verifiedSelector(BoundingBoxOverlayButtonHookInstaller.UPDATE_ALIAS),
                        resolver.verifiedSelector(BoundingBoxOverlayButtonHookInstaller.SETUP_BUTTON_ALIAS),
                        resolver.verifiedSelector(BoundingBoxOverlayButtonHookInstaller.VECTOR_TIMES_ALIAS),
                        resolver.verifiedSelector(BoundingBoxOverlayButtonHookInstaller.VECTOR_PLUS_ALIAS));
    }
}
