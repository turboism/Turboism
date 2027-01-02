package dev.turboism.bootstrap.contributor.export;

import dev.turboism.bootstrap.installer.export.VerifiedExportSettingsHookInstaller;
import dev.turboism.bootstrap.installer.export.VerifiedProtectedExportHookInstaller;
import dev.turboism.bootstrap.policy.HookContributor;
import dev.turboism.bootstrap.policy.HookEnvironment;
import dev.turboism.bootstrap.weave.HostClassLocator;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.exportsettings.dialog.RuntimeExportSettingsAuthority;
import dev.turboism.exportsettings.host.ExportSettingsHostProfile;
import dev.turboism.exportsettings.host.ProtectedExportChooserProfile;
import dev.turboism.kernel.KernelRuntime;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Declarative contributor for the verified export-settings hook and its
 * protected-export chooser redirect seam.
 *
 * <p>Both transformers install in {@link Phase#HOST_RESOLVED} with an unbound
 * passthrough bridge; {@link #bind(HookEnvironment)} publishes the runtime
 * authority in {@link Phase#RUNTIME_STARTED}. The returned handle closes the
 * chooser redirect seam first so transformed exporter bytecode never outlives
 * the callbacks it invokes.</p>
 */
public final class ExportSettingsHookContributor implements HookContributor {

    private final AtomicReference<InstalledState> activeState = new AtomicReference<>();

    @Override
    public String id() {
        return "TURBOISM_EXPORT_SETTINGS_HOOK";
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
        final var host = environment.host().orElseThrow();
        final var profile = environment
                .hostProfile(
                        HostArtifactDigestCache.cached(host.artifact()),
                        ExportSettingsHostProfile::forArtifact,
                        ExportSettingsHostProfile::forReviewedVersion)
                .orElseThrow(() -> new IllegalStateException("Unsupported export-settings host artifact"));
        final VerifiedExportSettingsHookInstaller installer =
                VerifiedExportSettingsHookInstaller.fromHostProfileForEarlyInstall(
                        environment.instrumentation(), profile, host.classLoader(), environment.loadedClasses());
        try {
            installer.install();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            installer.close();
            throw failure;
        }
        final ProtectedExportOutcome protectedExport = installProtectedExportChooserHook(environment, host);
        final InstalledState state = new InstalledState(installer, protectedExport);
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
        final RuntimeExportSettingsAuthority authority = runtime.exportSettingsAuthority();
        authority.hostGeneration(
                runtime.hostAccess().editorUiLifecycle().snapshot().generation());
        state.attachAuthority(authority);
        state.installer.bind(authority);
        runtime.info("bootstrap", id() + " installation=COMPLETE");
        if (state.protectedExport.installer != null) {
            authority.markProtectedExportRedirectSeamInstalled();
            runtime.info("bootstrap", "TURBOISM_PROTECTED_EXPORT_HOOK installation=COMPLETE");
        } else if (state.protectedExport.warningMessage != null) {
            runtime.warn("bootstrap", state.protectedExport.warningMessage);
        }
    }

    /**
     * Installs the protected-export chooser redirect on the exporter driver.
     *
     * <p>The transformer adds the bytecode seam on {@code com/live2d/cubism/doc/model/exporter/b};
     * until {@link #bind(HookEnvironment)} publishes the authority, the unbound bridge passes every
     * pick through unchanged. Failure degrades to checked-always-reject: the authority keeps
     * serving the dialog hook and every armed attempt is refused because the staging redirect
     * cannot be proven.</p>
     *
     * <p>The seam is skipped unless the bound contract granted the orchestration capability: a
     * compatibility binding that did not reach its declared generation carries structural
     * evidence only, so the redirect would run without the contract it belongs to.</p>
     */
    private static ProtectedExportOutcome installProtectedExportChooserHook(
            final HookEnvironment environment, final HostClassLocator.LocatedHost host) {
        if (!environment.capabilityAdmitted(
                ProtectedExportChooserProfile.ADAPTER_SLICE_ID, ProtectedExportChooserProfile.CAPABILITY_ID)) {
            return ProtectedExportOutcome.skipped(
                    "Turboism protected-export chooser redirect unavailable; the bound contract withheld its "
                            + "orchestration capability");
        }
        VerifiedProtectedExportHookInstaller installer = null;
        try {
            final var profile = environment
                    .hostProfile(
                            HostArtifactDigestCache.cached(host.artifact()),
                            ProtectedExportChooserProfile::forArtifact,
                            ProtectedExportChooserProfile::forReviewedVersion)
                    .orElseThrow(() -> new IllegalStateException("Unsupported protected-export chooser host artifact"));
            installer = VerifiedProtectedExportHookInstaller.fromHostProfile(
                    environment.instrumentation(), profile, host.classLoader(), environment.loadedClasses());
            if (!installer.install()) {
                installer.close();
                return ProtectedExportOutcome.skipped(
                        "Turboism protected-export chooser redirect unavailable; checked export stays rejected");
            }
            return ProtectedExportOutcome.installed(installer);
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
            return ProtectedExportOutcome.skipped("Turboism protected-export chooser hook disabled safely: "
                    + failure.getClass().getName());
        }
    }

    private record ProtectedExportOutcome(VerifiedProtectedExportHookInstaller installer, String warningMessage) {
        private static ProtectedExportOutcome installed(final VerifiedProtectedExportHookInstaller installer) {
            return new ProtectedExportOutcome(installer, null);
        }

        private static ProtectedExportOutcome skipped(final String warningMessage) {
            return new ProtectedExportOutcome(null, warningMessage);
        }
    }

    private static final class InstalledState {
        private final VerifiedExportSettingsHookInstaller installer;
        private final ProtectedExportOutcome protectedExport;
        private RuntimeExportSettingsAuthority boundAuthority;
        private boolean closed;

        private InstalledState(
                final VerifiedExportSettingsHookInstaller installer, final ProtectedExportOutcome protectedExport) {
            this.installer = installer;
            this.protectedExport = protectedExport;
        }

        private synchronized void attachAuthority(final RuntimeExportSettingsAuthority authority) {
            this.boundAuthority = authority;
        }

        private synchronized void close() {
            if (closed) {
                return;
            }
            closed = true;
            try {
                if (protectedExport.installer != null) {
                    protectedExport.installer.close();
                }
            } finally {
                try {
                    installer.close();
                } finally {
                    if (boundAuthority != null) {
                        boundAuthority.resetHost();
                        boundAuthority = null;
                    }
                }
            }
        }
    }
}
