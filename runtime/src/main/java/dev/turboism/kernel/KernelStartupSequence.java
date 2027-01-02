package dev.turboism.kernel;

import dev.turboism.adapter.HostVerificationEvidence;
import dev.turboism.adapter.host.HostInstanceDescriptor;
import dev.turboism.adapter.host.HostSession;
import dev.turboism.core.diagnostics.PluginWorkBudgetEvent;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.diagnostics.RecentPreviewDiagnostics;
import dev.turboism.home.LegacyHomeMigration;
import dev.turboism.home.TurboismHomeLayout;
import dev.turboism.ingress.HostRuntimeIngress;
import dev.turboism.kernel.logging.CubismLoggerBridge;
import dev.turboism.kernel.logging.NativeLogGate;
import dev.turboism.kernel.report.KernelReportWriter;
import dev.turboism.kernel.wiring.KernelAutoMeshGuardFactory;
import dev.turboism.kernel.wiring.KernelHostAdmission;
import dev.turboism.kernel.wiring.KernelHostFeatureServices;
import dev.turboism.kernel.wiring.StartupBanner;
import dev.turboism.kernel.wiring.StartupCrashMarker;
import dev.turboism.kernel.wiring.StartupPhaseTimer;
import dev.turboism.mapping.verification.compat.CompatibilityResolution;
import dev.turboism.mapping.verification.jar.ArtifactJarSession;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * The startup sequence behind {@link KernelRuntime#start}: admission, host-services preparation,
 * plugin loading, initial reports and the startup banner.
 *
 * <p>The sequence is a package-private collaborator rather than part of the runtime object because
 * it owns only transient bootstrap state. It returns a fully started {@link KernelRuntime} whose
 * mutable bindings are already installed, so a failed bootstrap leaves no half-started runtime
 * reachable by a caller.</p>
 */
final class KernelStartupSequence {

    private static final StartupBanner STARTUP_BANNER = new StartupBanner();

    private KernelStartupSequence() {}

    /**
     * Prepares the host services, runs trusted bootstrap installation, then loads plugins.
     * A failed bootstrap callback prevents plugin initialization and tears down the prepared
     * runtime. The caller owns any hook handles installed by its callback and must close them
     * if this method fails.
     *
     * @param requestedHome runtime home directory
     * @param verificationRecord project/workspace mapping record
     * @param editorModelVerificationRecord editor-model mapping record
     * @param coreRuntimeVerificationRecord optional Core mapping record
     * @param mainToolbarVerificationRecord optional main-toolbar mapping record
     * @param embeddedPanelVerificationRecord optional embedded-panel mapping record
     * @param topMenuVerificationRecord optional top-menu mapping record
     * @param editorFileCommandsVerificationRecord optional typed file-command mapping record
     * @param controlAppearanceVerificationRecord optional native control-appearance mapping record
     * @param externalAppIntegrationVerificationRecord optional external-application integration record
     * @param boundingBoxOverlayVerificationRecord optional overlay mapping record
     * @param statusBarVerificationRecord optional status-bar mapping record
     * @param clipMaskVerificationRecord optional clip-mask mapping record
     * @param autoBackupVerificationRecord optional auto-backup mapping record
     * @param protectedExportVerificationRecord optional protected-export mapping record
     * @param hostArtifact actual Editor artifact
     * @param coreArtifact actual Core artifact when present
     * @param hostClassLoader loader owning the host classes
     * @param hostResolution admission decision, or null for the legacy exact path
     * @param beforePlugins trusted bootstrap work that must finish before plugin code runs
     * @param afterPlugins work that runs once every plugin has loaded
     * @param workspaceControlVerificationRecord optional record that admits workspace control
     * @param sessionSafeMode {@code true} when Safe Mode is enabled for this session only
     * @return the started runtime
     * @throws IOException if runtime files cannot be prepared
     */
    static KernelRuntime start(
            final Path requestedHome,
            final Path verificationRecord,
            final Path editorModelVerificationRecord,
            final Path coreRuntimeVerificationRecord,
            final Path mainToolbarVerificationRecord,
            final Path embeddedPanelVerificationRecord,
            final Path topMenuVerificationRecord,
            final Path editorFileCommandsVerificationRecord,
            final Path controlAppearanceVerificationRecord,
            final Path externalAppIntegrationVerificationRecord,
            final Path boundingBoxOverlayVerificationRecord,
            final Optional<Path> statusBarVerificationRecord,
            final Optional<Path> clipMaskVerificationRecord,
            final Path autoBackupVerificationRecord,
            final Optional<Path> protectedExportVerificationRecord,
            final Path hostArtifact,
            final Path coreArtifact,
            final ClassLoader hostClassLoader,
            final CompatibilityResolution hostResolution,
            final java.util.function.Consumer<KernelRuntime> beforePlugins,
            final java.util.function.Consumer<KernelRuntime> afterPlugins,
            final Optional<Path> workspaceControlVerificationRecord,
            final boolean sessionSafeMode,
            final EditorCommandSliceRecords editorCommandSliceRecords)
            throws IOException {
        Objects.requireNonNull(beforePlugins, "beforePlugins");
        Objects.requireNonNull(afterPlugins, "afterPlugins");
        Objects.requireNonNull(statusBarVerificationRecord, "statusBarVerificationRecord");
        Objects.requireNonNull(clipMaskVerificationRecord, "clipMaskVerificationRecord");
        Objects.requireNonNull(protectedExportVerificationRecord, "protectedExportVerificationRecord");
        Objects.requireNonNull(workspaceControlVerificationRecord, "workspaceControlVerificationRecord");
        Objects.requireNonNull(editorCommandSliceRecords, "editorCommandSliceRecords");
        final Path normalizedHostArtifact = Objects.requireNonNull(hostArtifact, "hostArtifact")
                .toAbsolutePath()
                .normalize();
        KernelHostAdmission.requireAdmittedEditorRelease(normalizedHostArtifact, hostResolution);
        final TurboismHomeLayout layout = TurboismHomeLayout.create(requestedHome);
        final Path home = layout.home();
        LegacyHomeMigration.migrate(home);
        final var pendingPlugins = new dev.turboism.pluginmanagement.PendingPluginOperations(home).apply();
        KernelRuntime.requireSafePendingPlugins(pendingPlugins);

        final ClassLoader verifiedHostClassLoader = Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        final KernelLog log = KernelLog.openSession(
                layout.runtimeLogsDir(),
                Clock.systemUTC(),
                ProcessHandle.current().pid(),
                KernelLog.Sink.NONE);
        final var runtimeConfig = new dev.turboism.config.RuntimeConfigRepository(
                        home, diagnostic -> log.warn("config", diagnostic))
                .read();
        log.setMinimumLevel(runtimeConfig.path("logLevel").asText("INFO"));
        log.setMaxStorageMiB(runtimeConfig
                .path("maxLogStorageMiB")
                .asInt(dev.turboism.sdk.runtime.RuntimeSettings.DEFAULT_MAX_LOG_STORAGE_MIB));
        if (!pendingPlugins.applied()) {
            log.warn(
                    "plugin-management",
                    pendingPlugins.code()
                            + ": installed plugins kept; failed intent retained. Review pending changes in Plugin Management.");
        }
        dev.turboism.runtime.log.RuntimeDiagnostics.install(log);
        RuntimeScheduler scheduler = null;
        HostRuntimeIngress ingress = null;
        LocalPluginRuntime plugins = null;
        final StartupPhaseTimer startupTimer = new StartupPhaseTimer(System::nanoTime);
        // Host admission is suspected of parking on the host EDT; the per-thread delta names how
        // much of it the startup thread spent blocked instead of working.
        final dev.turboism.ui.host.EdtDispatch.Contention edtBeforeHostAdmission =
                dev.turboism.ui.host.EdtDispatch.threadContention();
        final java.util.Map<String, long[]> edtBeforeHostAdmissionLabels =
                dev.turboism.ui.host.EdtDispatch.labelSnapshot();
        try {
            // Provisional: Cubism writes the Environment Settings language onto the
            // process default locale as the editor starts, which is later than this
            // first resolution. Re-resolved once the host is verified and ACTIVE.
            java.util.concurrent.atomic.AtomicReference<java.util.Locale> effectiveLocale =
                    new java.util.concurrent.atomic.AtomicReference<>(
                            resolveEffectiveLocale(runtimeConfig, message -> log.warn("i18n", message)));
            log.info("i18n", "Using startup locale " + effectiveLocale.get().toLanguageTag());
            log.info("runtime", "Starting Turboism 0.1 Developer Preview at " + home);
            if (sessionSafeMode) {
                log.info(
                        "runtime",
                        "Session Safe Mode active: third-party plugins, startup optimization hooks, and automatic updates are disabled for this session");
            }
            startupTimer.completed("configuration", message -> log.info("startup", message));
            // Unified event-driven startup appearance coordination: reads any persisted
            // theme off the EDT, waits for FlatLaf + PanelUI readiness via event signals,
            // captures the native off-canvas background and persists runtime properties off
            // the EDT, then applies a single FlatLaf.updateUI() pass on the EDT (or safely
            // degrades to a single PanelUI repair pass when no theme is active).
            KernelHostFeatureServices.startStartupAppearance(home, verifiedHostClassLoader, log);
            scheduler = createScheduler(log);
            RecentPreviewDiagnostics.install(message -> log.warn("recent-preview", message));
            ingress = new HostRuntimeIngress(
                    effectiveLocale::get,
                    new dev.turboism.adapter.cubism.textureatlas.ConfigTextureAtlasSelectionStore(
                            home, diagnostic -> log.warn("config", diagnostic)));
            startupTimer.completed("appearance-and-services", message -> log.info("startup", message));

            final Path normalizedVerificationRecord = Objects.requireNonNull(verificationRecord, "verificationRecord")
                    .toAbsolutePath()
                    .normalize();
            final Path normalizedCoreArtifact =
                    coreArtifact == null ? null : coreArtifact.toAbsolutePath().normalize();
            final HostVerificationEvidence.Slice projectWorkspace = KernelHostAdmission.editorSlice(
                    normalizedVerificationRecord,
                    normalizedHostArtifact,
                    verifiedHostClassLoader,
                    hostResolution,
                    "project-workspace");
            final HostVerificationEvidence.Slice editorModel = KernelHostAdmission.editorSlice(
                    Objects.requireNonNull(editorModelVerificationRecord, "editorModelVerificationRecord")
                            .toAbsolutePath()
                            .normalize(),
                    normalizedHostArtifact,
                    verifiedHostClassLoader,
                    hostResolution,
                    "editor-model");
            // Compatibility-bound hosts admit slices individually: a record is
            // only present when the slice's full contract was verified, so
            // optional slices accumulate conditionally instead of requiring
            // every record path up front.
            HostVerificationEvidence evidence = HostVerificationEvidence.withEditorModel(projectWorkspace, editorModel);
            if (coreRuntimeVerificationRecord != null && normalizedCoreArtifact != null) {
                evidence = evidence.addingCoreRuntime(KernelHostAdmission.editorSlice(
                        coreRuntimeVerificationRecord.toAbsolutePath().normalize(),
                        normalizedCoreArtifact,
                        verifiedHostClassLoader,
                        hostResolution,
                        "core-model-read"));
            }
            if (mainToolbarVerificationRecord != null) {
                evidence = evidence.addingMainToolbar(KernelHostAdmission.editorSlice(
                        mainToolbarVerificationRecord.toAbsolutePath().normalize(),
                        normalizedHostArtifact,
                        verifiedHostClassLoader,
                        hostResolution,
                        "ui-main-toolbar"));
            }
            if (embeddedPanelVerificationRecord != null) {
                evidence = evidence.addingEmbeddedPanel(KernelHostAdmission.editorSlice(
                        embeddedPanelVerificationRecord.toAbsolutePath().normalize(),
                        normalizedHostArtifact,
                        verifiedHostClassLoader,
                        hostResolution,
                        "ui-embedded-panel"));
            }
            if (topMenuVerificationRecord != null) {
                evidence = evidence.addingTopMenu(KernelHostAdmission.editorSlice(
                        topMenuVerificationRecord.toAbsolutePath().normalize(),
                        normalizedHostArtifact,
                        verifiedHostClassLoader,
                        hostResolution,
                        "ui-top-menu"));
            }
            if (editorFileCommandsVerificationRecord != null) {
                // The typed file commands pin their own selectors so a host without the
                // unrelated top-menu selectors still admits save and open.
                evidence = evidence.addingEditorFileCommands(KernelHostAdmission.editorSlice(
                        editorFileCommandsVerificationRecord.toAbsolutePath().normalize(),
                        normalizedHostArtifact,
                        verifiedHostClassLoader,
                        hostResolution,
                        "editor-file-commands"));
            }
            if (controlAppearanceVerificationRecord != null) {
                // Palette filtering reads version-specific native member names from this record,
                // so the UI layer never restates which release exposes which accessor.
                evidence = evidence.addingControlAppearance(KernelHostAdmission.editorSlice(
                        controlAppearanceVerificationRecord.toAbsolutePath().normalize(),
                        normalizedHostArtifact,
                        verifiedHostClassLoader,
                        hostResolution,
                        "ui-control-appearance"));
            }
            if (externalAppIntegrationVerificationRecord != null) {
                // The WebSocket package arrived in 5.1.00, so this slice binds on its own and a
                // 5.0.x host keeps the top menu and every menu command it can replay.
                evidence = evidence.addingExternalAppIntegration(KernelHostAdmission.editorSlice(
                        externalAppIntegrationVerificationRecord
                                .toAbsolutePath()
                                .normalize(),
                        normalizedHostArtifact,
                        verifiedHostClassLoader,
                        hostResolution,
                        "integration-external-app"));
            }
            if (boundingBoxOverlayVerificationRecord != null) {
                evidence = evidence.addingBoundingBoxOverlayButton(KernelHostAdmission.editorSlice(
                        boundingBoxOverlayVerificationRecord.toAbsolutePath().normalize(),
                        normalizedHostArtifact,
                        verifiedHostClassLoader,
                        hostResolution,
                        "ui-bounding-box-overlay"));
            }
            if (workspaceControlVerificationRecord.isPresent()) {
                evidence = evidence.addingWorkspaceControl(KernelHostAdmission.editorSlice(
                        workspaceControlVerificationRecord
                                .orElseThrow()
                                .toAbsolutePath()
                                .normalize(),
                        normalizedHostArtifact,
                        verifiedHostClassLoader,
                        hostResolution,
                        CompatibilityResolution.WORKSPACE_CONTROL_SLICE));
            }
            if (editorCommandSliceRecords.modeling().isPresent()) {
                evidence = evidence.addingEditorCommandModeling(KernelHostAdmission.editorSlice(
                        editorCommandSliceRecords
                                .modeling()
                                .orElseThrow()
                                .toAbsolutePath()
                                .normalize(),
                        normalizedHostArtifact,
                        verifiedHostClassLoader,
                        hostResolution,
                        "editor-command-modeling"));
            }
            if (editorCommandSliceRecords.animation().isPresent()) {
                evidence = evidence.addingEditorCommandAnimation(KernelHostAdmission.editorSlice(
                        editorCommandSliceRecords
                                .animation()
                                .orElseThrow()
                                .toAbsolutePath()
                                .normalize(),
                        normalizedHostArtifact,
                        verifiedHostClassLoader,
                        hostResolution,
                        "editor-command-animation"));
            }
            if (editorCommandSliceRecords.export().isPresent()) {
                evidence = evidence.addingEditorCommandExport(KernelHostAdmission.editorSlice(
                        editorCommandSliceRecords
                                .export()
                                .orElseThrow()
                                .toAbsolutePath()
                                .normalize(),
                        normalizedHostArtifact,
                        verifiedHostClassLoader,
                        hostResolution,
                        "editor-command-export"));
            }
            if (editorCommandSliceRecords.extended().isPresent()) {
                evidence = evidence.addingEditorCommandExtended(KernelHostAdmission.editorSlice(
                        editorCommandSliceRecords
                                .extended()
                                .orElseThrow()
                                .toAbsolutePath()
                                .normalize(),
                        normalizedHostArtifact,
                        verifiedHostClassLoader,
                        hostResolution,
                        "editor-command-extended"));
            }
            if (editorCommandSliceRecords.shapeCopyPaste().isPresent()) {
                evidence = evidence.addingShapeCopyPaste(KernelHostAdmission.editorSlice(
                        editorCommandSliceRecords
                                .shapeCopyPaste()
                                .orElseThrow()
                                .toAbsolutePath()
                                .normalize(),
                        normalizedHostArtifact,
                        verifiedHostClassLoader,
                        hostResolution,
                        dev.turboism.mapping.verification.compat.CompatibilityResolution.SHAPE_COPY_PASTE_SLICE));
            }
            if (editorCommandSliceRecords.canvasOverlay().isPresent()) {
                evidence = evidence.addingCanvasOverlay(KernelHostAdmission.editorSlice(
                        editorCommandSliceRecords
                                .canvasOverlay()
                                .orElseThrow()
                                .toAbsolutePath()
                                .normalize(),
                        normalizedHostArtifact,
                        verifiedHostClassLoader,
                        hostResolution,
                        dev.turboism.mapping.verification.compat.CompatibilityResolution.CANVAS_OVERLAY_SLICE));
            }
            if (editorCommandSliceRecords.deformBrush().isPresent()) {
                evidence = evidence.addingDeformBrush(KernelHostAdmission.editorSlice(
                        editorCommandSliceRecords
                                .deformBrush()
                                .orElseThrow()
                                .toAbsolutePath()
                                .normalize(),
                        normalizedHostArtifact,
                        verifiedHostClassLoader,
                        hostResolution,
                        dev.turboism.mapping.verification.compat.CompatibilityResolution.DEFORM_BRUSH_SLICE));
            }
            if (editorCommandSliceRecords.tempSnapshot().isPresent()) {
                evidence = evidence.addingTempSnapshot(KernelHostAdmission.editorSlice(
                        editorCommandSliceRecords
                                .tempSnapshot()
                                .orElseThrow()
                                .toAbsolutePath()
                                .normalize(),
                        normalizedHostArtifact,
                        verifiedHostClassLoader,
                        hostResolution,
                        dev.turboism.mapping.verification.compat.CompatibilityResolution.TEMP_SNAPSHOT_SLICE));
            }
            final HostVerificationEvidence evidenceWithCore = evidence;
            final HostVerificationEvidence evidenceWithStatus = statusBarVerificationRecord
                    .map(record -> record.toAbsolutePath().normalize())
                    .map(record -> evidenceWithCore.addingStatusBar(KernelHostAdmission.editorSlice(
                            record, normalizedHostArtifact, verifiedHostClassLoader, hostResolution, "ui-status-bar")))
                    .orElse(evidenceWithCore);
            final HostVerificationEvidence evidenceWithClipMask = clipMaskVerificationRecord
                    .map(record -> record.toAbsolutePath().normalize())
                    .map(record -> evidenceWithStatus.addingClipMask(KernelHostAdmission.editorSlice(
                            record, normalizedHostArtifact, verifiedHostClassLoader, hostResolution, "clipmask")))
                    .orElse(evidenceWithStatus);
            final HostVerificationEvidence evidenceWithAutoBackup = autoBackupVerificationRecord == null
                    ? evidenceWithClipMask
                    : evidenceWithClipMask.addingAutoBackup(KernelHostAdmission.editorSlice(
                            autoBackupVerificationRecord.toAbsolutePath().normalize(),
                            normalizedHostArtifact,
                            verifiedHostClassLoader,
                            hostResolution,
                            "autobackup"));
            // Reader parsing and selector attestation are pure work on the startup thread, so their
            // cost is reported apart from the binding hand-off that follows.
            startupTimer.completed("verification-records", message -> log.info("startup", message));
            final HostSession.State hostState;
            final dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService fileChooserHistory;
            final dev.turboism.exportsettings.dialog.RuntimeExportSettingsAuthority exportSettings;
            final KernelRuntime runtime;
            final dev.turboism.exportsettings.orchestration.ProtectedExportOrchestrator protectedExport;
            // Share one ArtifactJarSession across main host binding and protected-export
            // initialization so both phases reuse the open JarFile, parsed metadata, class bytes,
            // and attested-owner sets, then release everything deterministically before plugins load.
            try (ArtifactJarSession ignoredStartupArchiveSession = ArtifactJarSession.open()) {
                hostState = ingress.publish(new HostInstanceDescriptor(
                        "cubism-" + ProcessHandle.current().pid(), evidenceWithAutoBackup));
                if (hostState == HostSession.State.ACTIVE) {
                    log.info("host", "Verified Cubism project/workspace adapter connected");
                } else {
                    final String failure = ingress.lastFailure()
                            .map(value -> value.code() + ": " + value.message())
                            .orElse("No detailed failure");
                    log.warn("host", "Host adapter entered " + hostState + ": " + failure);
                }
                if (hostState != HostSession.State.ACTIVE) {
                    throw new IllegalStateException("Cubism host admission failed before plugin loading");
                }
                startupTimer.completed("host-bind", message -> log.info("startup", message));
                final dev.turboism.ui.host.EdtDispatch.Contention edtAfterHostAdmission =
                        dev.turboism.ui.host.EdtDispatch.threadContention();
                log.info(
                        "startup",
                        "Host admission EDT hand-off: calls="
                                + (edtAfterHostAdmission.calls() - edtBeforeHostAdmission.calls())
                                + " waitMs="
                                + (edtAfterHostAdmission.waitMillis() - edtBeforeHostAdmission.waitMillis())
                                + " hotSpots="
                                + dev.turboism.ui.host.EdtDispatch.costliestLabelsSince(
                                        edtBeforeHostAdmissionLabels, 4));

                // The host class is observable, and this runtime therefore starts, before
                // Cubism finishes applying File -> Environment Settings -> General ->
                // Language to the process default locale. Re-resolve now that the host is
                // verified and ACTIVE so plugin message bundles follow the language the
                // user actually sees; an explicit -Dturboism.locale or config locale still
                // outranks the host in resolveStartup. The first resolution already
                // reported operator/config diagnostics, hence the silent sink here.
                final java.util.Locale hostVerifiedLocale = resolveEffectiveLocale(runtimeConfig, message -> {});
                if (!hostVerifiedLocale.equals(effectiveLocale.get())) {
                    log.info(
                            "i18n",
                            "Host locale " + hostVerifiedLocale.toLanguageTag() + " supersedes the startup locale "
                                    + effectiveLocale.get().toLanguageTag());
                    effectiveLocale.set(hostVerifiedLocale);
                }

                fileChooserHistory = KernelHostFeatureServices.createFileChooserHistoryService(
                        separateExportSaveDirectorySupplier(home, log));
                plugins = new LocalPluginRuntime(
                        home,
                        scheduler,
                        ingress.adapterAccess(),
                        log,
                        ingress.adapterAccess().parameterLifecycle(),
                        fileChooserHistory,
                        effectiveLocale.get(),
                        CoreShellRuntime.frameworkAdmission(),
                        sessionSafeMode);
                // Host-level export-settings policy. It is created before plugin loading so every
                // plugin's contribution registry is reachable from the native dialog, and identity is
                // read from the same live host snapshots the rest of the runtime uses.
                final dev.turboism.exportsettings.host.HostDocumentExportSettingsIdentitySource identitySource =
                        new dev.turboism.exportsettings.host.HostDocumentExportSettingsIdentitySource(
                                dev.turboism.adapter.host.HostSessionSnapshotSource.forSession(
                                        ingress.adapterAccess().adapters().projectWorkspace()));
                exportSettings = new dev.turboism.exportsettings.dialog.RuntimeExportSettingsAuthority(() ->
                        identitySource.activeModel(dev.turboism.exportsettings.dialog.ExportSettingsIdentity::new));
                exportSettings.exportLifecycleCoordinator(
                        ingress.adapterAccess().editorObjectLifecycle().exportLifecycle());
                exportSettings.hostGeneration(
                        ingress.adapterAccess().editorUiLifecycle().snapshot().generation());
                plugins.bindExportSettingsAuthority(exportSettings);
                exportSettings.locale(effectiveLocale.get());
                exportSettings.pluginSettingsBridge(plugins::hasPluginSettings, plugins::showPluginSettingsModal);
                // The user-visible veto surface: every rejected/failed protected-export
                // confirmation names its localized reason and remediation instead of dying silently.
                final java.util.function.Consumer<dev.turboism.exportsettings.dialog.ExportSettingsVetoDiagnostic>
                        vetoSurface = diagnostic -> dev.turboism.exportsettings.dialog.ExportSettingsVetoDialog.present(
                        diagnostic, effectiveLocale.get());
                exportSettings.vetoReporter(vetoSurface);
                final KernelReportWriter reportWriter = new KernelReportWriter(
                        layout.runtimeStateDir(),
                        diagnostic -> log.warn(
                                "preview-report",
                                diagnostic.code() + " " + diagnostic.reportType() + ": " + diagnostic.message()));
                runtime = new KernelRuntime(
                        home,
                        log,
                        scheduler,
                        ingress,
                        plugins,
                        new LocalPluginRuntime.LoadReport(List.of(), List.of(), List.of()),
                        reportWriter,
                        "runtime-" + UUID.randomUUID(),
                        normalizedVerificationRecord,
                        normalizedHostArtifact,
                        effectiveLocale.get(),
                        hostResolution);
                // The orchestrator is a degraded-capability seam: when the record is absent or the
                // pinned chain fails, no orchestrator is bound and checked export stays rejected. It is
                // built once the runtime exists because the orchestration owner is read from the
                // capability table at export time, and plugins only load afterwards.
                protectedExport = KernelProtectedExportFactory.createProtectedExportOrchestrator(
                        protectedExportVerificationRecord,
                        normalizedHostArtifact,
                        verifiedHostClassLoader,
                        hostResolution,
                        exportSettings,
                        ingress,
                        layout,
                        log,
                        vetoSurface,
                        () -> {
                            final LocalPluginRuntime.LoadReport report = runtime.loadReport();
                            return report == null ? List.of() : report.loaded();
                        },
                        plugins.eventBroker(),
                        effectiveLocale.get());
            }
            if (protectedExport != null) {
                exportSettings.protectedExportOrchestrator(protectedExport);
            }
            runtime.bindFileChooserHistoryService(fileChooserHistory);
            runtime.bindExportSettingsAuthority(exportSettings);
            runtime.bindProtectedExportOrchestrator(protectedExport);
            bindAutoMeshGuard(runtime, plugins, ingress, scheduler, effectiveLocale.get(), log);
            dev.turboism.adapter.cubism.warpalt.NativeArtMeshSymmetryBridge.bindPersistenceDirectory(
                    layout.runtimeDataDir());
            final LocalPluginRuntime loadedPlugins = plugins;
            runtime.loadPluginsAfterBootstrap(
                    boundedRuntime -> {
                        beforePlugins.accept(boundedRuntime);
                        startupTimer.completed("runtime-hooks", message -> log.info("startup", message));
                    },
                    boundedRuntime -> {
                        loadedPlugins.autoMeshSelection().flushLegacyMigration();
                        startupTimer.completed("plugin-loading", message -> log.info("startup", message));
                        afterPlugins.accept(boundedRuntime);
                        startupTimer.completed("hook-binding", message -> log.info("startup", message));
                    });
            // Only publish startup after the hooks and plugin listeners are ready.
            ingress.adapterAccess()
                    .editorLifecycleEvents()
                    .publishStartup(KernelHostAdmission.startupHostVersion(normalizedHostArtifact, hostResolution));
            runtime.writeInitialReports(hostState);
            publishStartupBanner(plugins, log, runtime, verifiedHostClassLoader);
            startupTimer.completed("reports-and-banner", message -> log.info("startup", message));
            KernelRuntime.confirmFrameworkHealthAfterPluginApply(
                    pendingPlugins,
                    () -> dev.turboism.update.FrameworkUpdateHealth.startupSucceeded(
                            home, message -> log.info("updates", message)),
                    message -> log.warn("updates", message));
            StartupCrashMarker.clear(home, message -> log.warn("startup", message));
            return runtime;
        } catch (RuntimeException | Error failure) {
            KernelShutdownOrchestrator.abortStart(plugins, ingress, scheduler, log, failure);
            RecentPreviewDiagnostics.uninstall();
            throw failure;
        }
    }

    /**
     * Binds the Auto Mesh guard policy to the runtime services the Editor already runs.
     *
     * <p>The policy is bound before plugins load, so the transformed funnels never report to an
     * unbound runtime once a custom algorithm is registered. A host whose Editor-model resolver is
     * unavailable keeps the unbound state, which answers "not handled" for every confirmation and
     * therefore leaves the Editor's own Auto Mesh Generate untouched.</p>
     *
     * <p>The session selection is bound even when the policy is not, because the selector row reads
     * it independently of whether the guard can resolve host targets.</p>
     */
    private static void bindAutoMeshGuard(
            final KernelRuntime runtime,
            final LocalPluginRuntime plugins,
            final HostRuntimeIngress ingress,
            final RuntimeScheduler scheduler,
            final java.util.Locale locale,
            final KernelLog log) {
        runtime.bindAutoMeshSelection(plugins.autoMeshSelection());
        final dev.turboism.mapping.verification.resolver.VerifiedMemberResolver resolver;
        try {
            resolver = ingress.editorModelResolver();
        } catch (IllegalStateException unavailable) {
            log.warn("automesh", "Auto Mesh guard stays unbound: the Editor-model resolver is unavailable");
            return;
        }
        runtime.bindAutoMeshGuard(KernelAutoMeshGuardFactory.create(
                plugins.autoMeshSelection(),
                resolver,
                ingress.adapterAccess().modelAccess(),
                notification ->
                        ingress.adapterAccess().adapters().statusToolbar().notifyStatus(notification),
                scheduler,
                locale,
                message -> log.warn("automesh", message)));
        log.info("automesh", "Auto Mesh guard policy bound to the runtime dispatch");
    }

    /**
     * Resolves the runtime's effective locale from the configuration, the host language and
     * the JVM display locale, in the frozen {@code PluginLocaleResolver} precedence.
     *
     * @param runtimeConfigTurboism runtime configuration
     * @param diagnostics receives the resolver's locale-source diagnostics
     * @return the resolved locale, never {@code null}
     */
    private static java.util.Locale resolveEffectiveLocale(
            final com.fasterxml.jackson.databind.node.ObjectNode runtimeConfigTurboism,
            final java.util.function.Consumer<String> diagnostics) {
        return dev.turboism.i18n.PluginLocaleResolver.resolveStartup(
                runtimeConfigTurboism.path("locale").asText(""),
                dev.turboism.i18n.CubismHostLocale.resolve(),
                java.util.Locale.getDefault(java.util.Locale.Category.DISPLAY),
                diagnostics);
    }

    private static RuntimeScheduler createScheduler(final KernelLog log) {
        final Clock clock = Clock.systemUTC();
        // A failed task keeps its exception so the log names the fault instead of only the status.
        final java.util.function.Consumer<PluginWorkBudgetEvent> diagnosticSink = event -> {
            final String message =
                    event.pluginId() + " " + event.taskId() + " " + event.phase() + " " + event.decision();
            if (event.failure() == null) {
                log.warn("scheduler", message);
            } else {
                log.error("scheduler", message, event.failure());
            }
        };
        return new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                // Plugin actions are dispatched asynchronously and commonly invoke
                // host operations (undo/redo, menu work) that legitimately take longer
                // than the 500ms registry default; a too-tight timeout timed the
                // history panel's undo/redo actions out and tripped the circuit
                // breaker (CIRCUIT_OPEN rejected every later action).
                new PluginWorkExecutorRegistry(5_000L, 1, 64, diagnosticSink, clock),
                diagnosticSink);
    }

    private static void publishStartupBanner(
            final LocalPluginRuntime pluginRuntime,
            final KernelLog log,
            final KernelRuntime runtime,
            final ClassLoader hostClassLoader) {
        final LocalPluginRuntime.StartupEnvironment environment = pluginRuntime.startupEnvironment();
        STARTUP_BANNER.publish(
                List.of(log::banner, rendered -> publishNativeStartup(hostClassLoader, rendered, log)),
                new StartupBanner.Details(
                        StartupBanner.frameworkDisplayVersion(),
                        dev.turboism.runtime.env.JavaRuntimeIdentity.current().displayName(),
                        runtime.hostAccess().cubismEditorVersion().orElse(""),
                        runtime.loadReport().loaded().size(),
                        environment.pythonConfiguration().enabled(),
                        environment.discoveredScriptCount()));
    }

    /**
     * Writes the banner and the follow-up notice into the Cubism log palette as one ordered write.
     *
     * <p>The bridge widens the host logger level for the whole write and restores it on close, so
     * one connection per startup keeps the host configuration untouched between the two messages.
     * </p>
     */
    private static void publishNativeStartup(
            final ClassLoader hostClassLoader, final String banner, final KernelLog log) {
        NativeLogGate.publishWhenReady(
                () -> withHostLogger(hostClassLoader, bridge -> {
                    for (final String line : banner.split("\\n", -1)) {
                        bridge.write(KernelLog.Level.INFO, "startup", line, null);
                    }
                    bridge.write(
                            KernelLog.Level.INFO,
                            "runtime",
                            "Turboism started. Open Turboism Logs for framework details.",
                            null);
                }),
                message -> log.debug("runtime", message));
    }

    static java.util.function.BooleanSupplier separateExportSaveDirectorySupplier(
            final Path home, final KernelLog log) {
        final var config =
                new dev.turboism.config.RuntimeConfigRepository(home, diagnostic -> log.warn("config", diagnostic));
        return () -> config.read()
                .path("hooks")
                .path("startup")
                .path("separateExportSaveDirectory")
                .asBoolean(false);
    }

    private static void withHostLogger(final ClassLoader hostClassLoader, final Consumer<CubismLoggerBridge> write) {
        CubismLoggerBridge bridge = null;
        try {
            bridge = CubismLoggerBridge.connect(hostClassLoader);
            write.accept(bridge);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("cubism log bridge is unavailable", failure);
        } finally {
            if (bridge != null) {
                bridge.close();
            }
        }
    }
}
