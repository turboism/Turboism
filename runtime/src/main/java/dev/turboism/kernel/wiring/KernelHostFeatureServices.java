package dev.turboism.kernel.wiring;

import dev.turboism.adapter.cubism.archive.NativeDocumentArchiveBridge;
import dev.turboism.adapter.cubism.archive.RuntimeDocumentArchiveService;
import dev.turboism.adapter.cubism.command.NativeEditorCommandIds;
import dev.turboism.adapter.cubism.command.export.RuntimeModelExportHooks;
import dev.turboism.adapter.cubism.lifecycle.ExportLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.NativeProjectLifecycleBridge;
import dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator;
import dev.turboism.adapter.host.RuntimeHostAdapterAccess;
import dev.turboism.automesh.AutoMeshSelectionState;
import dev.turboism.automesh.host.NativeAutoMeshBridge;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.filechooser.RuntimeFileChooserHistoryService;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.internal.core.CoreUpdateService;
import dev.turboism.internal.core.CubismJvmSettingsService;
import dev.turboism.internal.core.GuidePreferences;
import dev.turboism.internal.core.KeybindingService;
import dev.turboism.internal.core.OptimizationSettingsService;
import dev.turboism.internal.core.ShellServices;
import dev.turboism.internal.core.UpdateNotesService;
import dev.turboism.kernel.logging.KernelLogSink;
import dev.turboism.keybinding.RuntimeKeybindingService;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.script.RuntimeScriptService;
import dev.turboism.sdk.cubism.ProjectFileOperation;
import dev.turboism.sdk.cubism.ProjectFileOperationResult;
import dev.turboism.sdk.cubism.archive.DocumentArchiveSettings;
import dev.turboism.sdk.cubism.filechooser.FileChooserHistoryService;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.runtime.RuntimeSettings;
import dev.turboism.sdk.runtime.RuntimeSettingsService;
import dev.turboism.ui.appearance.StartupAppearanceCoordinator;
import dev.turboism.ui.panel.NativePanelTabFloatingBridge;
import dev.turboism.ui.settings.ProcessSettingsContributions;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Owns host-level feature service bindings and subsystem wiring helpers for the kernel runtime.
 *
 * <p>Isolating host-feature wiring (file-chooser history, export-settings authority, protected
 * export, auto-mesh guard, keybindings, archive lifecycle, settings contributions, startup
 * appearance, and script discovery) in {@code dev.turboism.kernel.wiring} keeps
 * {@code dev.turboism.kernel} focused on lifecycle orchestration without widening its package
 * coupling.</p>
 */
public final class KernelHostFeatureServices {

    private volatile FileChooserHistoryService fileChooserHistoryService;
    private volatile NativeAutoMeshBridge.Handler autoMeshGuard;
    private volatile AutoMeshSelectionState autoMeshSelection;

    /** Creates an unbound host-feature service holder. */
    public KernelHostFeatureServices() {}

    /**
     * Returns the shared file-chooser history service, lazily creating it if not yet bound.
     *
     * @param separateExportSaveDirectory supplier indicating whether separate export save directories are enabled
     * @return shared file-chooser history service
     */
    public FileChooserHistoryService fileChooserHistoryService(
            final java.util.function.BooleanSupplier separateExportSaveDirectory) {
        FileChooserHistoryService service = fileChooserHistoryService;
        if (service == null) {
            synchronized (this) {
                service = fileChooserHistoryService;
                if (service == null) {
                    service = createFileChooserHistoryService(separateExportSaveDirectory);
                    fileChooserHistoryService = service;
                }
            }
        }
        return service;
    }

    /**
     * Binds the shared file-chooser history service if none is bound yet.
     *
     * @param service shared file-chooser history service
     */
    public void bindFileChooserHistoryService(final FileChooserHistoryService service) {
        synchronized (this) {
            if (fileChooserHistoryService == null) {
                fileChooserHistoryService = Objects.requireNonNull(service, "service");
            }
        }
    }

    /**
     * Returns the bound Auto Mesh guard handler, if present.
     *
     * @return optional bound guard handler
     */
    public Optional<NativeAutoMeshBridge.Handler> autoMeshGuard() {
        return Optional.ofNullable(autoMeshGuard);
    }

    /**
     * Binds the Auto Mesh guard handler if none is bound yet.
     *
     * @param handler Auto Mesh guard handler
     */
    public void bindAutoMeshGuard(final NativeAutoMeshBridge.Handler handler) {
        synchronized (this) {
            if (autoMeshGuard == null) {
                autoMeshGuard = Objects.requireNonNull(handler, "handler");
            }
        }
    }

    /**
     * Returns the bound session Auto Mesh selection state.
     *
     * @return bound Auto Mesh selection state
     * @throws IllegalStateException if no selection was bound
     */
    public AutoMeshSelectionState autoMeshSelection() {
        final AutoMeshSelectionState selection = autoMeshSelection;
        if (selection == null) {
            throw new IllegalStateException("auto mesh selection is not bound");
        }
        return selection;
    }

    /**
     * Binds the session Auto Mesh selection state if none is bound yet.
     *
     * @param selection Auto Mesh selection state
     */
    public void bindAutoMeshSelection(final AutoMeshSelectionState selection) {
        synchronized (this) {
            if (autoMeshSelection == null) {
                autoMeshSelection = Objects.requireNonNull(selection, "selection");
            }
        }
    }

    /**
     * Withdraws the Auto Mesh guard policy and drops the session selection.
     */
    public void closeAutoMeshGuard() {
        autoMeshGuard = null;
        autoMeshSelection = null;
    }

    /**
     * Creates a new runtime file-chooser history service configured by {@code separateExportSaveDirectory}.
     *
     * @param separateExportSaveDirectory supplier indicating whether separate export save directories are enabled
     * @return new file-chooser history service
     */
    public static FileChooserHistoryService createFileChooserHistoryService(
            final java.util.function.BooleanSupplier separateExportSaveDirectory) {
        return new RuntimeFileChooserHistoryService(
                Objects.requireNonNull(separateExportSaveDirectory, "separateExportSaveDirectory"));
    }

    /**
     * Starts event-driven startup appearance coordination.
     *
     * @param home Turboism home directory
     * @param hostClassLoader verified host classloader
     * @param log runtime log sink
     */
    public static void startStartupAppearance(
            final Path home, final ClassLoader hostClassLoader, final KernelLogSink log) {
        new StartupAppearanceCoordinator(
                        home,
                        hostClassLoader,
                        () -> log.info("runtime", "Early theme appearance injected from persisted selection"),
                        message -> log.info("appearance", message))
                .start();
    }

    /**
     * Counts the Python scripts discovered under {@code home}.
     *
     * @param home Turboism home directory
     * @return discovered script count
     */
    public static int discoveredScriptCount(final Path home) {
        return RuntimeScriptService.discoveredScriptCount(home);
    }

    /**
     * Checks whether a plugin has contributed settings controls for the given host identity.
     *
     * @param hostAccessIdentity host-access identity key
     * @param pluginId plugin identifier
     * @return {@code true} when settings contributions exist
     */
    public static boolean hasPluginSettings(final Object hostAccessIdentity, final String pluginId) {
        return !ProcessSettingsContributions.forHost(hostAccessIdentity)
                .snapshotForPlugin(pluginId)
                .isEmpty();
    }

    /**
     * Assembles the {@link ShellServices} facade for the framework shell.
     *
     * @param runtimeSettings runtime settings service
     * @param cubismJvmSettings Cubism JVM settings service
     * @param optimizationSettings optimization settings service
     * @param hostAccessIdentity host-access identity key for settings contributions
     * @param pluginManagement plugin management service
     * @param log runtime log sink
     * @param updateService framework update service
     * @param keybindingService keybinding service
     * @param guidePreferences guide preferences
     * @param updateNotesService update notes service
     * @param home Turboism home directory
     * @param sessionSafeMode whether session Safe Mode is active
     * @return assembled {@link ShellServices}
     */
    public static ShellServices createShellServices(
            final RuntimeSettingsService runtimeSettings,
            final CubismJvmSettingsService cubismJvmSettings,
            final OptimizationSettingsService optimizationSettings,
            final Object hostAccessIdentity,
            final CorePluginManagement pluginManagement,
            final dev.turboism.sdk.runtime.RuntimeLogReader log,
            final CoreUpdateService updateService,
            final KeybindingService keybindingService,
            final GuidePreferences guidePreferences,
            final UpdateNotesService updateNotesService,
            final Path home,
            final boolean sessionSafeMode) {
        return new ShellServices(
                runtimeSettings,
                cubismJvmSettings,
                optimizationSettings,
                ProcessSettingsContributions.forHost(hostAccessIdentity),
                pluginManagement,
                NativePanelTabFloatingBridge::toggle,
                log,
                updateService,
                keybindingService,
                guidePreferences,
                updateNotesService,
                Optional.of(home),
                sessionSafeMode);
    }

    /**
     * Handle for the runtime keybinding service wiring.
     *
     * @param service the keybinding service facade exposed to shell and plugins
     * @param starter starts (loads and installs) the keybinding service
     * @param closer closes the keybinding service on runtime teardown
     */
    public record KeybindingHandle(KeybindingService service, Runnable starter, AutoCloseable closer) {}

    /**
     * Creates and attaches the runtime keybinding service.
     *
     * @param home Turboism home directory
     * @param hostAccess host adapter access surface
     * @param pluginDisplayName resolver for plugin display names
     * @param eventBroker session event broker
     * @param log runtime log sink
     * @return handle to the wired keybinding service
     */
    public static KeybindingHandle createKeybindingService(
            final Path home,
            final RuntimeHostAdapterAccess hostAccess,
            final Function<String, String> pluginDisplayName,
            final RuntimeEventBroker eventBroker,
            final KernelLogSink log) {
        final RuntimeKeybindingService service = new RuntimeKeybindingService(
                home.resolve("state").resolve("runtime").resolve("keybindings.properties"),
                hostAccess.editorUiActionRouter(),
                pluginDisplayName,
                message -> log.warn("keybindings", message),
                NativeEditorCommandIds::commandIdForNativeId);
        service.attachEventBroker(eventBroker);
        return new KeybindingHandle(
                service,
                () -> {
                    try {
                        service.load();
                        service.install();
                    } catch (RuntimeException failure) {
                        log.warn("keybindings", "Keybinding service startup failed safely: " + failure);
                    }
                },
                service);
    }

    /**
     * Returns the consumer that applies document-archive settings to the native archive bridge.
     *
     * @return archive settings applier
     */
    public static Consumer<DocumentArchiveSettings> archiveSettingsApplier() {
        return NativeDocumentArchiveBridge::applySettings;
    }

    /**
     * Applies initial document-archive settings from {@link RuntimeSettings}.
     *
     * @param settings initial runtime settings
     */
    public static void applyArchiveSettings(final RuntimeSettings settings) {
        NativeDocumentArchiveBridge.applySettings(
                new DocumentArchiveSettings(settings.writeConfigToProjectFile(), settings.useStandaloneFormat()));
    }

    /**
     * Wires document-archive and runtime model-export hooks onto the project and export lifecycle
     * coordinators.
     *
     * @param projectFiles project-file lifecycle coordinator
     * @param exportLifecycle export lifecycle coordinator
     * @param sessionEventBroker session event broker
     * @return idempotent cleanup handle that unregisters all archive and export hooks
     */
    public static AutoCloseable bindArchiveLifecycle(
            final ProjectFileLifecycleCoordinator projectFiles,
            final ExportLifecycleCoordinator exportLifecycle,
            final RuntimeEventBroker sessionEventBroker) {
        final RuntimeDocumentArchiveService archiveService = NativeDocumentArchiveBridge.service();
        archiveService.attachEventBroker(sessionEventBroker);
        final Consumer<ProjectFileOperation> archiveBeforeListener = archiveService::onBeforeProjectFileOperation;
        final Consumer<ProjectFileOperationResult> archiveCompletionListener =
                archiveService::onProjectFileOperationCompleted;
        projectFiles.registerBeforeListener(archiveBeforeListener);
        projectFiles.registerCompletionListener(archiveCompletionListener);
        final Registration internalArchiveRegistration = projectFiles.registerInternalArchiveListener(
                new ProjectFileLifecycleCoordinator.InternalArchiveLifecycleListener() {
                    @Override
                    public void onDocumentOpened(
                            final String documentId, final Path archivePath, final ClassLoader hostLoader) {
                        try {
                            archiveService.onDocumentOpened(documentId, archivePath, hostLoader);
                        } catch (IOException failure) {
                            RuntimeDiagnostics.warn(
                                    "archive",
                                    "Document archive extension read failed safely on open for "
                                            + archivePath + ": "
                                            + failure.getClass().getName() + ": "
                                            + failure.getMessage());
                        }
                    }

                    @Override
                    public void onDocumentSaved(final String documentId, final Path savedArchivePath) {
                        archiveService.onDocumentSaved(documentId, savedArchivePath);
                    }

                    @Override
                    public void onDocumentClosed(final String documentId) {
                        archiveService.onDocumentClosed(documentId);
                    }
                });
        final NativeProjectLifecycleBridge.ArchiveLifecycleSink archiveSink =
                new NativeProjectLifecycleBridge.ArchiveLifecycleSink() {
                    @Override
                    public void associateDocumentPath(final String documentId, final Path archivePath) {
                        archiveService.associateDocumentPath(documentId, archivePath);
                    }

                    @Override
                    public void enrichActiveSaveContext(
                            final List<String> candidateDocumentIds, final Path targetPath) {
                        archiveService.enrichActiveSaveContext(candidateDocumentIds, targetPath);
                    }

                    @Override
                    public void onDocumentOpened(
                            final String documentId, final Path archivePath, final ClassLoader hostLoader)
                            throws IOException {
                        archiveService.onDocumentOpened(documentId, archivePath, hostLoader);
                    }
                };
        NativeProjectLifecycleBridge.setArchiveLifecycleSink(archiveSink);
        final Registration exportArchiveHookRegistration = exportLifecycle.bindInternalArchiveHook(
                new ExportLifecycleCoordinator.InternalRuntimeExportArchiveHook() {
                    @Override
                    public Path resolveTargetSavePath(final Path requestedPath) {
                        return archiveService.resolveTargetSavePath(requestedPath);
                    }

                    @Override
                    public Path exportRuntimeModel(
                            final String documentId, final Path requestedMoc3Path, final byte[] moc3Payload)
                            throws IOException {
                        return archiveService.exportRuntimeModel(documentId, requestedMoc3Path, moc3Payload);
                    }
                });
        final RuntimeModelExportHooks.Hook exportHook = new RuntimeModelExportHooks.Hook() {
            @Override
            public Path resolveTargetSavePath(final Path requestedPath) {
                return exportLifecycle.resolveRuntimeExportPath(requestedPath);
            }

            @Override
            public Path exportRuntimeModel(
                    final String documentId, final Path requestedMoc3Path, final byte[] moc3Payload)
                    throws IOException {
                return exportLifecycle.exportRuntimeModel(documentId, requestedMoc3Path, moc3Payload);
            }
        };
        RuntimeModelExportHooks.set(exportHook);
        final AtomicBoolean archiveCleanupClosed = new AtomicBoolean(false);
        return () -> {
            if (!archiveCleanupClosed.compareAndSet(false, true)) {
                return;
            }
            exportArchiveHookRegistration.close();
            internalArchiveRegistration.close();
            projectFiles.unregisterBeforeListener(archiveBeforeListener);
            projectFiles.unregisterCompletionListener(archiveCompletionListener);
            RuntimeModelExportHooks.clear(exportHook);
            NativeProjectLifecycleBridge.clearArchiveLifecycleSink(archiveSink);
            archiveService.detachEventBroker(sessionEventBroker);
        };
    }
}
