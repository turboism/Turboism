package dev.turboism.bootstrap.contributor.mesh;

import dev.turboism.automesh.AutoMeshAlgorithmCatalog;
import dev.turboism.automesh.AutoMeshSelectionState;
import dev.turboism.automesh.AutoMeshSelectorHost;
import dev.turboism.automesh.AutoMeshSelectorSource;
import dev.turboism.automesh.host.AutoMeshContainer;
import dev.turboism.automesh.host.AutoMeshFunnel;
import dev.turboism.automesh.host.AutoMeshHostProfile;
import dev.turboism.automesh.host.NativeAutoMeshBridge;
import dev.turboism.bootstrap.installer.mesh.VerifiedAutoMeshHookInstaller;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.kernel.KernelRuntime;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Declarative contributor for the verified Auto Mesh funnel guard and container attach hooks.
 *
 * <p>The guard answers one confirmation of the native Auto Mesh Generate entry. Until the runtime
 * binds a dispatch policy that resolves host targets, the policy answers "not handled" for every
 * confirmation, so the Editor's own generator keeps its geometry, its Undo group and its
 * diagnostics. The guard is installed anyway, because the transformed bytecode must be proven live
 * on a real host before a selector can depend on it.</p>
 *
 * <p>The attach hooks add the algorithm selector row to the three native containers. The row is
 * created only when a plugin algorithm is registered, so an Editor without an algorithm plugin
 * shows the native popup exactly as before.</p>
 */
public final class AutoMeshGuardHookContributor implements HookContributor {

    private static final String HOOK_ID = "TURBOISM_AUTOMESH_GUARD_HOOK";
    private static final String LOG_COMPONENT = "automesh";

    private final AtomicReference<InstalledState> activeState = new AtomicReference<>();

    @Override
    public String id() {
        return HOOK_ID;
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
    public boolean closesOnProcessExit() {
        return true;
    }

    /**
     * Auto-mesh admission: the ordinary reviewed-runtime gate plus this hook's own exact release
     * requirement.
     *
     * <p>The shared gate admits every reviewed build, and every reviewed build carries an
     * auto-mesh funnel profile, so the funnel and container selectors are pinned for every
     * build the shared gate admits. A build without a reviewed profile is refused when the
     * installer resolves it from the profile table.</p>
     */
    @Override
    public boolean admitted(final HookEnvironment environment) {
        return runtimeAdmitted(environment.profile(), environment.fullRuntimeAdmission());
    }

    /**
     * Executes {@code runtimeAdmitted}.
     *
     * @param profile the profile
     * @param fullRuntimeAdmission the fullRuntimeAdmission
     * @return the result
     */
    public static boolean runtimeAdmitted(final String profile, final boolean fullRuntimeAdmission) {
        return profile != null && fullRuntimeAdmission && ReviewedHostArtifacts.admitsFullRuntime(profile);
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) throws Exception {
        final var host = environment.host().orElseThrow();
        final AutoMeshHostProfile profile = environment
                .hostProfile(
                        HostArtifactDigestCache.cached(host.artifact()),
                        AutoMeshHostProfile::forArtifact,
                        AutoMeshHostProfile::forReviewedVersion)
                .orElseThrow(() -> new IllegalStateException("Unsupported auto mesh guard host artifact"));
        final AtomicReference<KernelRuntime> boundRuntime = new AtomicReference<>();
        final VerifiedAutoMeshHookInstaller installer = new VerifiedAutoMeshHookInstaller(
                environment.instrumentation(),
                profile,
                message -> {
                    final KernelRuntime runtime = boundRuntime.get();
                    if (runtime != null) {
                        runtime.warn(LOG_COMPONENT, message);
                    } else {
                        RuntimeDiagnostics.warn(LOG_COMPONENT, message);
                    }
                },
                host.classLoader(),
                environment.loadedClasses());
        try {
            installer.install();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            installer.close();
            throw failure;
        }
        final InstalledState state = new InstalledState(installer, boundRuntime);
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
        final KernelRuntime runtime = environment.runtime().orElseThrow();
        final AutoMeshSelectorHost selectorHost = selectorHostOf(runtime);
        state.boundRuntime.set(runtime);
        try {
            state.installer.bind(bridgeHandlerOf(runtime, selectorHost));
            state.attachSelectorHost(selectorHost);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            selectorHost.close();
            throw failure;
        }
        runtime.info("bootstrap", id() + " installation=COMPLETE");
    }

    /**
     * Builds the session selector host around the runtime's own catalog.
     *
     * <p>The host is created even while no algorithm is registered, because a plugin can register
     * one later and the containers are constructed lazily. A runtime without a composed plugin
     * runtime yields an empty listing, which adds no row.</p>
     *
     * <p>The row and the native guard must decide on one selection state, otherwise a preset the row
     * applies never reaches the mesh the guard computes. The runtime's bound instance is therefore
     * reused; only a runtime that has not bound one falls back to a catalog-backed state.</p>
     */
    private static AutoMeshSelectorHost selectorHostOf(final KernelRuntime runtime) {
        final AutoMeshSelectionState fallback = new AutoMeshSelectionState(new CatalogSession(runtime));
        final AutoMeshSelectorSource source = new AutoMeshSelectorSource() {
            @Override
            public List<dev.turboism.sdk.cubism.mesh.automesh.AutoMeshAlgorithm> algorithms() {
                return runtime.autoMeshCatalog()
                        .map(AutoMeshAlgorithmCatalog::algorithms)
                        .orElse(List.of());
            }

            @Override
            public AutoMeshSelectionState selection() {
                try {
                    return runtime.autoMeshSelection();
                } catch (IllegalStateException unbound) {
                    return fallback;
                }
            }
        };
        return new AutoMeshSelectorHost(
                source, runtime.effectiveLocale(), message -> runtime.warn(LOG_COMPONENT, message));
    }

    /**
     * Binds the funnels to whatever policy the runtime holds now, and routes container attaches to
     * the selector host.
     *
     * <p>The delegate resolves per confirmation instead of at install time, because the policy is
     * bound after plugins load and must survive a plugin reload without reinstalling the
     * transformers.</p>
     */
    private static NativeAutoMeshBridge.Handler bridgeHandlerOf(
            final KernelRuntime runtime, final AutoMeshSelectorHost selectorHost) {
        return new NativeAutoMeshBridge.Handler() {
            @Override
            public Boolean handle(final AutoMeshFunnel funnel, final Object[] hostArguments) {
                return runtime.autoMeshGuard()
                        .map(policy -> policy.handle(funnel, hostArguments))
                        .orElse(Boolean.FALSE);
            }

            @Override
            public void attach(final AutoMeshContainer container, final Object instance) {
                selectorHost.attach(instance);
            }
        };
    }

    /**
     * Session view over the runtime's own catalog.
     *
     * <p>The catalog owns the selection, so the row and the dispatch guard always agree on which
     * algorithm runs. A runtime without a composed plugin runtime reports no selection at all, which
     * is the Editor's own generator.</p>
     */
    private record CatalogSession(KernelRuntime runtime) implements dev.turboism.automesh.AutoMeshSessionAlgorithms {

        @Override
        public java.util.Optional<String> selectedAlgorithmId() {
            return runtime.autoMeshCatalog().flatMap(AutoMeshAlgorithmCatalog::selectedAlgorithmId);
        }

        @Override
        public java.util.Optional<dev.turboism.sdk.cubism.mesh.automesh.AutoMeshAlgorithm> find(
                final String algorithmId) {
            return runtime.autoMeshCatalog().flatMap(catalog -> catalog.find(algorithmId));
        }

        @Override
        public void select(final String algorithmId) {
            runtime.autoMeshCatalog().ifPresent(catalog -> catalog.select(algorithmId));
        }
    }

    /** Closes the installer first, so the host bytes are restored before the row owner disappears. */
    private static final class InstalledState implements AutoCloseable {
        private final VerifiedAutoMeshHookInstaller installer;
        private final AtomicReference<KernelRuntime> boundRuntime;
        private AutoMeshSelectorHost selectorHost;
        private boolean closed;

        private InstalledState(
                final VerifiedAutoMeshHookInstaller installer, final AtomicReference<KernelRuntime> boundRuntime) {
            this.installer = installer;
            this.boundRuntime = boundRuntime;
        }

        private synchronized void attachSelectorHost(final AutoMeshSelectorHost host) {
            if (closed) {
                host.close();
                return;
            }
            this.selectorHost = host;
        }

        @Override
        public synchronized void close() {
            if (closed) {
                return;
            }
            closed = true;
            try {
                installer.close();
            } finally {
                boundRuntime.set(null);
                if (selectorHost != null) {
                    selectorHost.close();
                    selectorHost = null;
                }
            }
        }
    }
}
