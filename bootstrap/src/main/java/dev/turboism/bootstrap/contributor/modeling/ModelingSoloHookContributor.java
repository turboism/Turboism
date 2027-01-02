package dev.turboism.bootstrap.contributor.modeling;

import dev.turboism.bootstrap.installer.modeling.VerifiedModelingSoloHookInstaller;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.bootstrap.policy.NativeOptimizationHookContributor;
import dev.turboism.bootstrap.weave.WeaveDeferral;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.modeling.ModelingSoloSliceLoader;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import java.util.Optional;
import java.util.Set;

/**
 * Declarative {@link HookContributor.Phase#RUNTIME_STARTED} contributor for modeling-view solo
 * state change hooks.
 *
 * <p>Resolves the reviewed {@code modeling-solo} verification slice from the runtime's admitted
 * {@code editor-model} resolver, installs the exit probes on {@code CEViewContext_ModelingView},
 * and restores the original bytecode on process exit.</p>
 */
public final class ModelingSoloHookContributor implements HookContributor {

    @Override
    public String id() {
        return "TURBOISM_MODELING_SOLO_HOOK";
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
    public boolean closesOnProcessExit() {
        return true;
    }

    @Override
    public Set<String> runtimeHookIds() {
        return Set.of("modeling-solo");
    }

    @Override
    public boolean admitted(final HookEnvironment environment) {
        return environment.runtimeSliceAdmitted("editor-model");
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) {
        final var runtime = environment.runtime().orElseThrow();
        final var host = environment.host().orElseThrow();
        final Optional<VerifiedMemberResolver> soloResolver =
                ModelingSoloSliceLoader.resolveFor(runtime.editorModelResolver());
        if (soloResolver.isEmpty()) {
            NativeOptimizationHookContributor.log(
                    environment, "TURBOISM_MODELING_SOLO_HOOK installation=SKIPPED reason=slice-unavailable");
            return () -> {};
        }
        final var coordinator = runtime.hostAccess().modelingSoloCoordinator();
        VerifiedModelingSoloHookInstaller installer = null;
        try {
            coordinator.connect(soloResolver.orElseThrow());
            installer = new VerifiedModelingSoloHookInstaller(
                    environment.instrumentation(),
                    soloResolver.orElseThrow(),
                    host.classLoader(),
                    coordinator,
                    environment.loadedClasses());
            installer.install();
            final VerifiedModelingSoloHookInstaller installed = installer;
            WeaveDeferral.afterWeave(() -> NativeOptimizationHookContributor.log(
                    environment,
                    "TURBOISM_MODELING_SOLO_HOOK installation=COMPLETE target=" + installed.targetBinaryClassName()));
            return () -> {
                try {
                    installed.close();
                } finally {
                    coordinator.disconnect();
                }
            };
        } catch (final Throwable failure) {
            // @containment-exempt: disconnects coordinator and closes installer before rethrow with fatal prioritized
            Throwable toThrow = failure;
            coordinator.disconnect();
            if (installer != null) {
                try {
                    installer.close();
                } catch (final Throwable cleanupFailure) {
                    // @containment-exempt: cleanup failure merged, prioritizing fatal error
                    toThrow = FatalErrors.mergeForCleanup(toThrow, cleanupFailure);
                }
            }
            FatalErrors.rethrowIfFatal(toThrow);
            NativeOptimizationHookContributor.log(
                    environment,
                    "Turboism modeling solo hook disabled safely: "
                            + toThrow.getClass().getName());
            throw new IllegalStateException("Modeling solo hook installation failed", toThrow);
        }
    }
}
