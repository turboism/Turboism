package dev.turboism.kernel;

import dev.turboism.core.lifecycle.PluginAdmissionView;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.exportsettings.host.ProtectedExportChooserProfile;
import dev.turboism.home.TurboismHomeLayout;
import dev.turboism.ingress.HostRuntimeIngress;
import dev.turboism.kernel.logging.KernelLogSink;
import dev.turboism.kernel.wiring.KernelPluginServicesFactory;
import dev.turboism.mapping.verification.SliceRegistry;
import dev.turboism.mapping.verification.compat.CompatibilityResolution;
import dev.turboism.mapping.verification.contract.SliceContract;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Builds the protected-export orchestration owner bound at kernel startup.
 *
 * <p>The factory is deliberately fail-open into a degraded capability instead of fail-closed into
 * an unchecked export: a rejected chain leaves no orchestrator bound, so the export-settings
 * authority keeps serving the native dialog while a checked export stays rejected.</p>
 */
public final class KernelProtectedExportFactory {

    private KernelProtectedExportFactory() {}

    /**
     * Builds the protected-export orchestrator when the reviewed record is present and its
     * whole pinned chain checks out (record hash, manifest agreement, byte-identical artifact,
     * static selector verification, host classloader attestation).
     *
     * <p>Any failure degrades to no orchestrator: the authority keeps serving the native dialog
     * and a checked option stays rejected, never silently downgraded to an unchecked export.</p>
     *
     * <p>The orchestrated owner is not a plugin id: it is whichever single plugin the capability
     * table admits for the protected-export surface, resolved from the live loaded plugin views on
     * every use because plugins load after this factory runs.</p>
     *
     * @param protectedExportVerificationRecord optional verification record for protected export
     * @param normalizedHostArtifact normalized host artifact path
     * @param verifiedHostClassLoader verified host classloader
     * @param hostResolution optional host compatibility resolution
     * @param exportSettings host-level export-settings authority
     * @param ingress active host runtime ingress
     * @param layout Turboism home layout
     * @param log runtime log sink
     * @param vetoSurface diagnostic consumer for vetoed or failed exports
     * @param loadedPlugins supplier of currently loaded plugin admission views
     * @param eventBroker optional runtime event broker
     * @param effectiveLocale effective runtime locale
     * @return the built orchestrator, or {@code null} when unavailable
     */
    public static dev.turboism.exportsettings.orchestration.ProtectedExportOrchestrator
            createProtectedExportOrchestrator(
                    final Optional<Path> protectedExportVerificationRecord,
                    final Path normalizedHostArtifact,
                    final ClassLoader verifiedHostClassLoader,
                    final CompatibilityResolution hostResolution,
                    final dev.turboism.exportsettings.dialog.RuntimeExportSettingsAuthority exportSettings,
                    final HostRuntimeIngress ingress,
                    final TurboismHomeLayout layout,
                    final KernelLogSink log,
                    final java.util.function.Consumer<dev.turboism.exportsettings.dialog.ExportSettingsVetoDiagnostic>
                            vetoSurface,
                    final java.util.function.Supplier<List<? extends PluginAdmissionView>> loadedPlugins,
                    final dev.turboism.core.event.RuntimeEventBroker eventBroker,
                    final Locale effectiveLocale) {
        if (protectedExportVerificationRecord.isEmpty()) {
            return null;
        }
        try {
            final Path record = protectedExportVerificationRecord.orElseThrow();
            final Optional<SliceContract> contract = hostResolution == null
                    ? Optional.empty()
                    : hostResolution.contractFor(ProtectedExportChooserProfile.ADAPTER_SLICE_ID);
            final VerifiedMemberResolver resolver = contract.isPresent()
                            && contract.orElseThrow().compatible()
                    ? SliceRegistry.PROTECTED_EXPORT
                            .resolverFactory()
                            .createCompatible(
                                    record, normalizedHostArtifact, verifiedHostClassLoader, contract.orElseThrow())
                    : SliceRegistry.PROTECTED_EXPORT
                            .resolverFactory()
                            .create(record, normalizedHostArtifact, verifiedHostClassLoader);
            final java.util.function.Supplier<java.util.Optional<String>> orchestrationOwner =
                    () -> admittedOrchestrationOwner(loadedPlugins.get(), log);
            final dev.turboism.exportsettings.orchestration.ProtectedExportOrchestrator.EdtDispatcher edt =
                    new dev.turboism.exportsettings.orchestration.ProtectedExportOrchestrator.EdtDispatcher() {
                        @Override
                        public <T> T call(final java.util.concurrent.Callable<T> action) throws Exception {
                            return dev.turboism.ui.host.EdtDispatch.callExact(
                                    "protected-export EDT operation",
                                    dev.turboism.ui.host.EdtDispatch.DEFAULT_ACCEPT_TIMEOUT,
                                    action);
                        }

                        @Override
                        public void submit(final Runnable task) {
                            dev.turboism.ui.host.EdtDispatch.post("protected-export EDT submission", task);
                        }
                    };
            final dev.turboism.sdk.cubism.core.MocLoader ownedMocLoader =
                    ingress.adapterAccess().coreRuntimeInfo().mocLoader();
            final VerifiedMemberResolver editorModelResolver = ingress.editorModelResolver();
            final dev.turboism.adapter.cubism.editor.EditorMocExportAccess mocExportAccess = editorModelResolver == null
                    ? null
                    : new dev.turboism.adapter.cubism.editor.EditorMocExportAccess(editorModelResolver);
            final dev.turboism.core.event.PluginEventOwnerKey lifecycleOwner =
                    eventBroker == null ? null : eventBroker.pluginOwner("dev.turboism.runtime.protected-export");
            final dev.turboism.exportsettings.orchestration.ProtectedExportOrchestrator.DocumentLifecycleSubscription
                    lifecycleSubscription = lifecycleOwner == null
                            ? listener -> () -> {}
                            : listener -> eventBroker.subscribe(
                                    lifecycleOwner,
                                    dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent.class,
                                    ignored -> listener.run());
            dev.turboism.exportsettings.watermark.ProtectedExportFastPngDecoder.install(
                    dev.turboism.adapter.cubism.optimization.modelopen.FastPngDecoder::tryDecodeToIntArgb);
            final dev.turboism.exportsettings.orchestration.ProtectedExportOrchestrator orchestrator =
                    new dev.turboism.exportsettings.orchestration.ProtectedExportOrchestrator(
                            new dev.turboism.exportsettings.host.VerifiedProtectedExportHostOperations(
                                    resolver,
                                    mocExportAccess,
                                    dev.turboism.exportsettings.dialog.SwingProtectedExportChooserPrompt.INSTANCE),
                            new dev.turboism.exportsettings.orchestration.ProtectedExportStaging(
                                    ownedMocLoader::load,
                                    ownedMocLoader
                                                    instanceof
                                                    dev.turboism.adapter.cubism.core.OwnedModelParameterWriter writer
                                            ? writer::writeParameterValue
                                            : null),
                            layout.runtimeStateDir().resolve("protected-export"),
                            orchestrationOwner,
                            "protected-export",
                            exportSettings::protectedExportRedirectSeamInstalled,
                            () -> orchestrationOwner
                                    .get()
                                    .map(exportSettings::pluginBindingLive)
                                    .orElse(false),
                            exportSettings::hostGeneration,
                            edt,
                            report -> {
                                log.info(
                                        "protected-export",
                                        "session=" + report.sessionId()
                                                + " reached=" + report.reached()
                                                + " published=" + report.published()
                                                + " failure=" + report.failureKey()
                                                + (report.failureDetail() == null
                                                        ? ""
                                                        : " detail=" + report.failureDetail()));
                                // A user-initiated chooser cancel explains itself; every other
                                // non-published terminal report must surface visibly.
                                if (!report.published()
                                        && !dev.turboism.exportsettings.orchestration.ProtectedExportOrchestrator
                                                .EXPORT_CANCELLED_KEY
                                                .equals(report.failureKey())) {
                                    vetoSurface.accept(
                                            new dev.turboism.exportsettings.dialog.ExportSettingsVetoDiagnostic(
                                                    report.failureKey() != null
                                                            ? report.failureKey()
                                                            : "protected-export.failed",
                                                    report.failureDetail()));
                                }
                            },
                            10_000L,
                            600_000L,
                            () -> loadHardeningPolicy(layout, orchestrationOwner),
                            dev.turboism.exportsettings.dialog.ProtectedExportWatermarkPromptDialog::prompt,
                            entry -> recordWatermarkLedger(layout, orchestrationOwner, entry, log),
                            effectiveLocale,
                            lifecycleSubscription);
            orchestrator.refusalReporter((key, detail) -> vetoSurface.accept(
                    new dev.turboism.exportsettings.dialog.ExportSettingsVetoDiagnostic(key, detail)));
            orchestrator.exportLifecycleCoordinator(
                    ingress.adapterAccess().editorObjectLifecycle().exportLifecycle());
            return orchestrator;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            log.warn(
                    "protected-export",
                    "Protected-export orchestration unavailable: "
                            + failure.getClass().getName());
            return null;
        }
    }

    private static dev.turboism.exportsettings.watermark.ProtectedExportHardeningPolicy loadHardeningPolicy(
            final TurboismHomeLayout layout, final java.util.function.Supplier<Optional<String>> orchestrationOwner) {
        final Optional<String> owner = orchestrationOwner.get();
        if (owner.isEmpty()) {
            return dev.turboism.exportsettings.watermark.ProtectedExportHardeningPolicy.DEFAULTS;
        }
        return dev.turboism.exportsettings.watermark.ProtectedExportHardeningPolicy.loadFromPluginConfig(
                layout.home().resolve("config").resolve(owner.orElseThrow()));
    }

    private static void recordWatermarkLedger(
            final TurboismHomeLayout layout,
            final java.util.function.Supplier<Optional<String>> orchestrationOwner,
            final dev.turboism.exportsettings.watermark.ProtectedExportWatermarkLedger.Entry entry,
            final KernelLogSink log) {
        final Optional<String> owner = orchestrationOwner.get();
        if (owner.isEmpty()) {
            return;
        }
        try {
            dev.turboism.exportsettings.watermark.ProtectedExportWatermarkLedger.append(
                    layout.plugin(owner.orElseThrow()).dataDir(), entry);
        } catch (IOException failure) {
            log.warn("protected-export", "Unable to persist watermark ledger entry: " + failure.getMessage());
        }
    }

    /**
     * Thread-safe holder for the host-level export-settings authority and protected-export
     * orchestrator owned by {@code KernelRuntime}.
     */
    public static final class HostState {
        private volatile dev.turboism.exportsettings.dialog.RuntimeExportSettingsAuthority exportSettingsAuthority;
        private volatile dev.turboism.exportsettings.orchestration.ProtectedExportOrchestrator
                protectedExportOrchestrator;

        /** Creates an unbound host export-settings state holder. */
        public HostState() {}

        /**
         * Returns the bound export-settings authority.
         *
         * @return bound export-settings authority
         * @throws IllegalStateException if the authority has not been bound yet
         */
        public dev.turboism.exportsettings.dialog.RuntimeExportSettingsAuthority exportSettingsAuthority() {
            final dev.turboism.exportsettings.dialog.RuntimeExportSettingsAuthority authority = exportSettingsAuthority;
            if (authority == null) {
                throw new IllegalStateException("export settings authority is not bound");
            }
            return authority;
        }

        /**
         * Binds the host-level export-settings authority if none is bound yet.
         *
         * @param authority export-settings authority
         */
        public void bindExportSettingsAuthority(
                final dev.turboism.exportsettings.dialog.RuntimeExportSettingsAuthority authority) {
            synchronized (this) {
                if (exportSettingsAuthority == null) {
                    exportSettingsAuthority = java.util.Objects.requireNonNull(authority, "authority");
                }
            }
        }

        /**
         * Binds the protected-export orchestrator if none is bound yet.
         *
         * @param orchestrator protected-export orchestrator, or {@code null} when unavailable
         */
        public void bindProtectedExportOrchestrator(
                final dev.turboism.exportsettings.orchestration.ProtectedExportOrchestrator orchestrator) {
            if (orchestrator == null) {
                return;
            }
            synchronized (this) {
                if (protectedExportOrchestrator == null) {
                    protectedExportOrchestrator = orchestrator;
                }
            }
        }

        /** Closes the protected-export orchestrator and export-settings authority if bound. */
        public void close() {
            final dev.turboism.exportsettings.orchestration.ProtectedExportOrchestrator orchestrator =
                    protectedExportOrchestrator;
            protectedExportOrchestrator = null;
            if (orchestrator != null) {
                try {
                    orchestrator.close();
                } catch (Throwable ignored) {
                    FatalErrors.rethrowIfFatal(ignored);
                }
            }
            final dev.turboism.exportsettings.dialog.RuntimeExportSettingsAuthority authority = exportSettingsAuthority;
            exportSettingsAuthority = null;
            if (authority != null) {
                authority.close();
            }
        }
    }

    /**
     * Builds a {@link KernelPluginServicesFactory.ExportSettingsRegistrar} backed by an optional
     * host-level {@link dev.turboism.exportsettings.dialog.RuntimeExportSettingsAuthority}.
     *
     * @param authoritySupplier supplier of the optional host-level export-settings authority
     * @return export-settings registrar for per-plugin service wiring
     */
    public static KernelPluginServicesFactory.ExportSettingsRegistrar exportSettingsRegistrar(
            final java.util.function.Supplier<dev.turboism.exportsettings.dialog.RuntimeExportSettingsAuthority>
                    authoritySupplier) {
        return (descriptor, generation, localization, scope) -> {
            final var registry = new dev.turboism.exportsettings.dialog.RuntimeExportSettingsContributionRegistry(
                    descriptor.id(), generation);
            scope.register(registry);
            final var authority = authoritySupplier.get();
            final Runnable binder = authority == null
                    ? () -> {}
                    : () -> {
                        final dev.turboism.sdk.plugin.Registration binding =
                                authority.register(descriptor.id(), generation, registry, key -> {
                                    final String text = localization.text(key);
                                    return text == null || text.isBlank() ? key : text;
                                });
                        scope.register(binding::close);
                    };
            return new KernelPluginServicesFactory.ExportSettingsRegistration(
                    registry, binder, registry.scopeCloseGuard());
        };
    }

    /**
     * Resolves the single plugin entitled to drive the protected-export pipeline from the
     * capability table.
     *
     * <p>Fail-closed by construction: with no entitled owner nothing arms, and a second entitled
     * owner is a configuration error that leaves the pipeline disarmed instead of picking one of
     * the two.</p>
     */
    private static java.util.Optional<String> admittedOrchestrationOwner(
            final List<? extends PluginAdmissionView> loaded, final KernelLogSink log) {
        if (loaded == null) {
            return java.util.Optional.empty();
        }
        try {
            return dev.turboism.core.lifecycle.CapabilityAdmission.admittedOwner(
                    loaded, dev.turboism.core.lifecycle.CapabilityAdmission.EXPORT_PROTECTED_ORCHESTRATION);
        } catch (RuntimeException failure) {
            log.warn("protected-export", "Orchestration owner is not admissible: " + failure.getMessage());
            return java.util.Optional.empty();
        }
    }
}
