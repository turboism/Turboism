package dev.turboism.bootstrap.contributor.ui;

import dev.turboism.adapter.cubism.profile.ObjectContextMenuHostProfile;
import dev.turboism.adapter.cubism.profile.ParameterPointContextMenuHostProfile;
import dev.turboism.bootstrap.installer.ui.VerifiedObjectContextMenuHookInstaller;
import dev.turboism.bootstrap.installer.ui.VerifiedParameterPointContextMenuHookInstaller;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostArtifactDigest;
import dev.turboism.ui.context.NativeObjectContextMenuBridge;
import dev.turboism.ui.context.NativeParameterPointContextMenuBridge;
import java.util.ArrayList;
import java.util.List;

/**
 * Declarative contributor for the object context-menu hook. The native
 * bridge registrations and both installers succeed or roll back as one unit,
 * matching the previous manual wiring.
 */
public final class ObjectContextMenuHookContributor implements HookContributor {

    @Override
    public String id() {
        return "TURBOISM_OBJECT_CONTEXT_MENU_HOOK";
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
        return java.util.Set.of("object-context-menu");
    }

    @Override
    public boolean admitted(final HookEnvironment environment) {
        return environment.hookRuntimeAdmitted();
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) throws Exception {
        final var runtime = environment.runtime().orElseThrow();
        final var host = environment.host().orElseThrow();
        final ObjectContextMenuHostProfile profile = environment
                .hostProfile(
                        HostArtifactDigest.cached(host.artifact()),
                        ObjectContextMenuHostProfile::forArtifact,
                        ObjectContextMenuHostProfile::forReviewedVersion)
                .orElseThrow(() -> new IllegalStateException("Unsupported object context-menu host artifact"));
        final var handler = runtime.hostAccess().objectContextMenuHandler();
        if (handler == null) {
            throw new IllegalStateException("Object context-menu runtime handler is unavailable");
        }
        final List<AutoCloseable> handles = new ArrayList<>(4);
        try {
            handles.add(NativeObjectContextMenuBridge.install(handler));
            final var parameterPointHandler = runtime.hostAccess().parameterPointMenuHandler();
            if (parameterPointHandler == null) {
                throw new IllegalStateException("Parameter-point context-menu runtime handler is unavailable");
            }
            handles.add(NativeParameterPointContextMenuBridge.install(parameterPointHandler));

            final VerifiedObjectContextMenuHookInstaller installer = new VerifiedObjectContextMenuHookInstaller(
                    environment.instrumentation(),
                    profile.bindings().stream()
                            .map(VerifiedObjectContextMenuHookInstaller.Binding::of)
                            .toList(),
                    host.classLoader(),
                    environment.loadedClasses());
            installer.install();
            handles.add(installer);

            final ParameterPointContextMenuHostProfile parameterPointProfile = environment
                    .hostProfile(
                            HostArtifactDigest.cached(host.artifact()),
                            ParameterPointContextMenuHostProfile::forArtifact,
                            ParameterPointContextMenuHostProfile::forReviewedVersion)
                    .orElseThrow(
                            () -> new IllegalStateException("Unsupported parameter-point context-menu host artifact"));
            final VerifiedParameterPointContextMenuHookInstaller parameterPointInstaller =
                    new VerifiedParameterPointContextMenuHookInstaller(
                            environment.instrumentation(),
                            parameterPointProfile.bindings(),
                            host.classLoader(),
                            environment.loadedClasses());
            parameterPointInstaller.install();
            handles.add(parameterPointInstaller);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            closeQuietly(handles);
            throw failure;
        }
        return () -> closeQuietly(handles);
    }

    private static void closeQuietly(final List<AutoCloseable> handles) {
        for (int index = handles.size() - 1; index >= 0; index--) {
            try {
                handles.get(index).close();
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                // Best-effort rollback; the install already failed closed.
            }
        }
    }
}
