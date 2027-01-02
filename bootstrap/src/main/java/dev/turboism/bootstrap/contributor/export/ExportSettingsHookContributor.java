package dev.turboism.bootstrap.contributor.export;

import dev.turboism.bootstrap.installer.export.VerifiedExportSettingsHookInstaller;
import dev.turboism.bootstrap.installer.export.VerifiedProtectedExportHookInstaller;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.bootstrap.weave.HostClassLocator;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.exportsettings.host.ExportSettingsHostProfile;
import dev.turboism.exportsettings.host.ProtectedExportChooserProfile;
import dev.turboism.kernel.KernelRuntime;
import dev.turboism.mapping.verification.HostArtifactDigest;

/**
 * Declarative contributor for the verified export-settings hook and its
 * protected-export chooser redirect seam.
 *
 * <p>The chooser redirect only exists while the dialog bridge is live, so the
 * seam installs inside this contributor right after the dialog hook succeeds;
 * the returned handle closes the seam first so transformed exporter bytecode
 * never outlives the callbacks it invokes.</p>
 */
public final class ExportSettingsHookContributor implements HookContributor {

    @Override
    public String id() {
        return "TURBOISM_EXPORT_SETTINGS_HOOK";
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
    public boolean closesOnProcessExit() {
        return true;
    }

    @Override
    public java.util.Set<String> runtimeHookIds() {
        return java.util.Set.of("protected-export");
    }

    /**
     * Admits the export-settings hook on reviewed and declared-generation compatible hosts
     * when the bound contract admits the protected-export slice.
     */
    @Override
    public boolean admitted(final HookEnvironment environment) {
        return environment.hookRuntimeAdmitted()
                && environment.sliceAdmitted(ProtectedExportChooserProfile.ADAPTER_SLICE_ID);
    }

    @Override
    public AutoCloseable install(final HookEnvironment environment) throws Exception {
        final KernelRuntime runtime = environment.runtime().orElseThrow();
        final var host = environment.host().orElseThrow();
        final var profile = environment
                .hostProfile(
                        HostArtifactDigest.cached(host.artifact()),
                        ExportSettingsHostProfile::forArtifact,
                        ExportSettingsHostProfile::forReviewedVersion)
                .orElseThrow(() -> new IllegalStateException("Unsupported export-settings host artifact"));
        final var authority = runtime.exportSettingsAuthority();
        authority.hostGeneration(
                runtime.hostAccess().editorUiLifecycle().snapshot().generation());
        final VerifiedExportSettingsHookInstaller installer = VerifiedExportSettingsHookInstaller.fromHostProfile(
                environment.instrumentation(), profile, authority, host.classLoader());
        try {
            installer.install();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            installer.close();
            throw failure;
        }
        runtime.info("bootstrap", id() + " installation=COMPLETE");
        final VerifiedProtectedExportHookInstaller protectedExportHook =
                installProtectedExportChooserHook(environment, runtime, host);
        return () -> {
            try {
                if (protectedExportHook != null) {
                    protectedExportHook.close();
                }
            } finally {
                try {
                    installer.close();
                } finally {
                    authority.resetHost();
                }
            }
        };
    }

    /**
     * Installs the protected-export chooser redirect on the exporter driver.
     *
     * <p>The bridge is already live from the export-settings hook, so this transformer only adds
     * the bytecode seam on {@code com/live2d/cubism/doc/model/exporter/b}. Failure degrades to
     * checked-always-reject: the authority keeps serving the dialog hook and every armed attempt
     * is refused because the staging redirect cannot be proven.</p>
     *
     * <p>The seam is skipped unless the bound contract granted the orchestration capability: a
     * compatibility binding that did not reach its declared generation carries structural
     * evidence only, so the redirect would run without the contract it belongs to.</p>
     */
    private static VerifiedProtectedExportHookInstaller installProtectedExportChooserHook(
            final HookEnvironment environment, final KernelRuntime runtime, final HostClassLocator.LocatedHost host) {
        if (!environment.capabilityAdmitted(
                ProtectedExportChooserProfile.ADAPTER_SLICE_ID, ProtectedExportChooserProfile.CAPABILITY_ID)) {
            runtime.warn(
                    "bootstrap",
                    "Turboism protected-export chooser redirect unavailable; the bound contract withheld its "
                            + "orchestration capability");
            return null;
        }
        VerifiedProtectedExportHookInstaller installer = null;
        try {
            final var profile = environment
                    .hostProfile(
                            HostArtifactDigest.cached(host.artifact()),
                            ProtectedExportChooserProfile::forArtifact,
                            ProtectedExportChooserProfile::forReviewedVersion)
                    .orElseThrow(() -> new IllegalStateException("Unsupported protected-export chooser host artifact"));
            installer = VerifiedProtectedExportHookInstaller.fromHostProfile(
                    environment.instrumentation(), profile, host.classLoader());
            if (!installer.install()) {
                installer.close();
                runtime.warn(
                        "bootstrap",
                        "Turboism protected-export chooser redirect unavailable; checked export stays rejected");
                return null;
            }
            runtime.exportSettingsAuthority().markProtectedExportRedirectSeamInstalled();
            runtime.info("bootstrap", "TURBOISM_PROTECTED_EXPORT_HOOK installation=COMPLETE");
            return installer;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            if (installer != null) {
                try {
                    installer.close();
                } catch (Throwable suppressed) {
                    FatalErrors.rethrowIfFatal(suppressed);
                    failure.addSuppressed(suppressed);
                }
            }
            runtime.warn(
                    "bootstrap",
                    "Turboism protected-export chooser hook disabled safely: "
                            + failure.getClass().getName());
            return null;
        }
    }
}
