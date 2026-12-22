package dev.turboism.bootstrap;

import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.adapter.cubism.optimization.baking.VerifiedAnimationBakingInstaller;
import dev.turboism.config.AnimationBakingPreference;
import dev.turboism.config.NativeOptimizationDiagnostics;
import dev.turboism.config.RuntimeStartupConfig;
import dev.turboism.config.optimization.OptimizationCatalog;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.nio.file.Path;

/**
 * Declarative premain contributor for animation baking acceleration.
 *
 * <p>Installs in {@link Phase#PREMAIN} before Cubism animation baking and timeline/Graph Editor
 * classes load, respects both the persisted preference / kill-switch policy and the explicit
 * {@link AnimationBakingBridge#VALIDATION_PROPERTY} override, and detaches cleanly on process
 * exit.</p>
 */
final class AnimationBakingHookContributor implements ReportedHookContributor {

    static final String HOOK_POLICY_ID = "cubism.animation.baking";

    @Override
    public String id() {
        return "TURBOISM_ANIMATION_BAKING";
    }

    @Override
    public String policyId() {
        return HOOK_POLICY_ID;
    }

    @Override
    public Phase phase() {
        return Phase.PREMAIN;
    }

    @Override
    public boolean closesOnProcessExit() {
        return true;
    }

    static boolean enabled(final RuntimeStartupConfig policy, final Path turboismHome) {
        final String validation = System.getProperty(AnimationBakingBridge.VALIDATION_PROPERTY);
        if (validation != null && !validation.isBlank()) {
            return Boolean.parseBoolean(validation.trim());
        }
        return policy != null && policy.hookEnabled(HOOK_POLICY_ID) && AnimationBakingPreference.read(turboismHome);
    }

    @Override
    public boolean admitted(final HookEnvironment environment) {
        final String validation = System.getProperty(AnimationBakingBridge.VALIDATION_PROPERTY);
        if (validation != null && !validation.isBlank()) {
            final boolean forced = Boolean.parseBoolean(validation.trim());
            if (!forced) {
                NativeOptimizationDiagnostics.installed(id(), "not-installed", "validation-disabled");
            }
            return forced;
        }
        final boolean requested =
                environment.plan().choice(OptimizationCatalog.ANIMATION_BAKING).enabled();
        final boolean admitted = environment.startupPolicy() != null
                && environment.startupPolicy().hookEnabled(HOOK_POLICY_ID)
                && requested;
        if (!admitted) {
            NativeOptimizationDiagnostics.installed(
                    id(), "not-installed", requested ? "policy-disabled" : "preference-disabled");
        }
        return admitted;
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) {
        try {
            final VerifiedAnimationBakingInstaller.Installation installation = VerifiedAnimationBakingInstaller.install(
                    environment.instrumentation(), code -> RuntimeDiagnostics.debug("animation-baking", code));
            RuntimeDiagnostics.debug(
                    "bootstrap",
                    "Animation baking status=" + installation.status() + ", transformOutcome="
                            + installation.transformOutcome());
            NativeOptimizationDiagnostics.installed(
                    id(),
                    installation.status() == VerifiedAnimationBakingInstaller.Status.INSTALLED
                            ? "installed"
                            : "not-installed",
                    installation.status().name());
            return () -> {
                try {
                    installation.close();
                } finally {
                    NativeOptimizationDiagnostics.installed(id(), "not-installed", "closed");
                }
            };
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            NativeOptimizationDiagnostics.installed(
                    id(), "failed", failure.getClass().getSimpleName());
            RuntimeDiagnostics.error("animation-baking", "Animation baking optimization disabled safely", failure);
            return () -> {};
        }
    }
}
