package dev.turboism.bootstrap.contributor.ui;

import dev.turboism.adapter.cubism.profile.ObjectContextMenuHostProfile;
import dev.turboism.adapter.cubism.profile.ParameterPointContextMenuHostProfile;
import dev.turboism.bootstrap.installer.ui.VerifiedObjectContextMenuHookInstaller;
import dev.turboism.bootstrap.installer.ui.VerifiedParameterPointContextMenuHookInstaller;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import dev.turboism.ui.context.NativeObjectContextMenuBridge;
import dev.turboism.ui.context.NativeParameterPointContextMenuBridge;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Declarative contributor for the object context-menu hook. The transformers
 * install in {@link Phase#HOST_RESOLVED} with unbound no-op bridges, and the
 * native bridge registrations bind in {@link Phase#RUNTIME_STARTED}; cleanup
 * restores transformers before dropping the bridges.
 */
public final class ObjectContextMenuHookContributor implements HookContributor {

    private final AtomicReference<InstalledState> activeState = new AtomicReference<>();

    @Override
    public String id() {
        return "TURBOISM_OBJECT_CONTEXT_MENU_HOOK";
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
        return java.util.Set.of("object-context-menu");
    }

    @Override
    public boolean admitted(final HookEnvironment environment) {
        return environment.hookRuntimeAdmitted();
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) throws Exception {
        final var host = environment.host().orElseThrow();
        final ObjectContextMenuHostProfile profile = environment
                .hostProfile(
                        HostArtifactDigestCache.cached(host.artifact()),
                        ObjectContextMenuHostProfile::forArtifact,
                        ObjectContextMenuHostProfile::forReviewedVersion)
                .orElseThrow(() -> new IllegalStateException("Unsupported object context-menu host artifact"));
        final ParameterPointContextMenuHostProfile parameterPointProfile = environment
                .hostProfile(
                        HostArtifactDigestCache.cached(host.artifact()),
                        ParameterPointContextMenuHostProfile::forArtifact,
                        ParameterPointContextMenuHostProfile::forReviewedVersion)
                .orElseThrow(() -> new IllegalStateException("Unsupported parameter-point context-menu host artifact"));

        final List<AutoCloseable> installers = new ArrayList<>(2);
        try {
            final VerifiedObjectContextMenuHookInstaller installer = new VerifiedObjectContextMenuHookInstaller(
                    environment.instrumentation(),
                    profile.bindings().stream()
                            .map(VerifiedObjectContextMenuHookInstaller.Binding::of)
                            .toList(),
                    host.classLoader(),
                    environment.loadedClasses());
            installer.install();
            installers.add(installer);

            final VerifiedParameterPointContextMenuHookInstaller parameterPointInstaller =
                    new VerifiedParameterPointContextMenuHookInstaller(
                            environment.instrumentation(),
                            parameterPointProfile.bindings(),
                            host.classLoader(),
                            environment.loadedClasses());
            parameterPointInstaller.install();
            installers.add(parameterPointInstaller);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            closeQuietly(installers);
            throw failure;
        }
        final InstalledState state = new InstalledState(installers);
        activeState.set(state);
        return () -> {
            activeState.compareAndSet(state, null);
            state.close();
        };
    }

    @Override
    public void bind(final HookEnvironment environment) {
        final InstalledState state = activeState.get();
        if (state == null) {
            return;
        }
        final var runtime = environment.runtime().orElseThrow();
        final var handler = runtime.hostAccess().objectContextMenuHandler();
        if (handler == null) {
            throw new IllegalStateException("Object context-menu runtime handler is unavailable");
        }
        final var parameterPointHandler = runtime.hostAccess().parameterPointMenuHandler();
        if (parameterPointHandler == null) {
            throw new IllegalStateException("Parameter-point context-menu runtime handler is unavailable");
        }
        final List<AutoCloseable> bridges = new ArrayList<>(2);
        try {
            bridges.add(NativeObjectContextMenuBridge.install(handler));
            bridges.add(NativeParameterPointContextMenuBridge.install(parameterPointHandler));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            closeQuietly(bridges);
            throw failure;
        }
        state.attachBridges(bridges);
    }

    private static final class InstalledState {
        private final List<AutoCloseable> installers;
        private final List<AutoCloseable> bridges = new ArrayList<>(2);
        private boolean closed;

        private InstalledState(final List<AutoCloseable> installers) {
            this.installers = installers;
        }

        private synchronized void attachBridges(final List<AutoCloseable> nextBridges) {
            if (closed) {
                closeQuietly(nextBridges);
                return;
            }
            bridges.addAll(nextBridges);
        }

        private synchronized void close() {
            if (closed) {
                return;
            }
            closed = true;
            closeQuietly(installers);
            closeQuietly(bridges);
            bridges.clear();
        }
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
