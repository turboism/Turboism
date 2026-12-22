package dev.turboism.bootstrap;

import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingTarget;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingTransformer;
import dev.turboism.config.AnimationBakingPreference;
import dev.turboism.config.NativeOptimizationDiagnostics;
import dev.turboism.config.RuntimeStartupConfig;
import dev.turboism.config.optimization.OptimizationCatalog;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostArtifactDigest;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Declarative {@link Phase#HOST_RESOLVED} contributor for animation baking acceleration.
 *
 * <p>Resolves the exact {@link AnimationBakingTarget} for the located Cubism host artifact,
 * respects both the persisted preference / kill-switch policy and the explicit
 * {@link AnimationBakingBridge#VALIDATION_PROPERTY} override, weaves through
 * {@link VerifiedInstall} against attested reference bytes, and restores rewritten classes and
 * bridge slots cleanly on process exit.</p>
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
        return Phase.HOST_RESOLVED;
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
        VerifiedAnimationBakingInstaller installer = null;
        try {
            final Optional<HostClassLocator.LocatedHost> locatedHost = environment.host();
            if (locatedHost.isEmpty()) {
                NativeOptimizationDiagnostics.installed(id(), "not-installed", "host-not-resolved");
                return () -> {};
            }
            final HostClassLocator.LocatedHost host = locatedHost.get();
            final Optional<AnimationBakingTarget> target = environment.hostProfile(
                    HostArtifactDigest.cached(host.artifact()),
                    AnimationBakingTarget::of,
                    AnimationBakingTarget::forReviewedVersion);
            if (target.isEmpty()) {
                NativeOptimizationDiagnostics.installed(id(), "not-installed", VerifiedInstall.ADMISSION_REFUSED);
                return () -> {};
            }
            final RuntimeStartupConfig policy = environment.startupPolicy() != null
                    ? environment.startupPolicy()
                    : environment.plan().policy();
            final InstallContext context = new InstallContext(
                    environment.instrumentation(),
                    host.artifact(),
                    host.classLoader(),
                    policy,
                    Runtime.version().feature(),
                    environment.loadedClassSnapshot(),
                    environment.admittedRuntimeGeneration());
            final boolean validationForced = isValidationForced();
            installer = new VerifiedAnimationBakingInstaller(context, target.get(), validationForced);
            installer.install();
            final AnimationBakingTransformer transformer = installer.transformer();
            RuntimeDiagnostics.debug(
                    "bootstrap",
                    "Animation baking status=INSTALLED, version=" + target.get().version() + ", transformOutcome="
                            + (transformer == null ? AnimationBakingTransformer.Outcome.NONE : transformer.outcome()));
            NativeOptimizationDiagnostics.installed(id(), "installed", "verified");
            final VerifiedAnimationBakingInstaller installed = installer;
            return () -> {
                try {
                    installed.close();
                } finally {
                    NativeOptimizationDiagnostics.installed(id(), "not-installed", "closed");
                }
            };
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            if (installer != null) {
                try {
                    installer.close();
                } catch (final Throwable suppressed) {
                    FatalErrors.rethrowIfFatal(suppressed);
                    failure.addSuppressed(suppressed);
                }
            }
            NativeOptimizationDiagnostics.installed(
                    id(), "failed", failure.getClass().getSimpleName());
            RuntimeDiagnostics.error("animation-baking", "Animation baking optimization disabled safely", failure);
            return () -> {};
        }
    }

    private static boolean isValidationForced() {
        final String validation = System.getProperty(AnimationBakingBridge.VALIDATION_PROPERTY);
        return validation != null && !validation.isBlank() && Boolean.parseBoolean(validation.trim());
    }
}
