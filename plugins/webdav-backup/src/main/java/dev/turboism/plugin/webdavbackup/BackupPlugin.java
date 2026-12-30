package dev.turboism.plugin.webdavbackup;

import dev.turboism.plugin.webdavbackup.application.AutoBackupDirectoryWatcher;
import dev.turboism.plugin.webdavbackup.application.ConfigBindingResult;
import dev.turboism.plugin.webdavbackup.application.WebDavConfigSchema;
import dev.turboism.plugin.webdavbackup.application.WebDavErrorMapper;
import dev.turboism.plugin.webdavbackup.application.WebDavSettingsBinding;
import dev.turboism.plugin.webdavbackup.application.WebDavSettingsContribution;
import dev.turboism.plugin.webdavbackup.application.WebDavSyncHistory;
import dev.turboism.plugin.webdavbackup.application.WebDavUploadCoordinator;
import dev.turboism.plugin.webdavbackup.ui.WebDavBackupWindow;
import dev.turboism.plugin.webdavbackup.ui.WebDavBackupWindowCoordinator;
import dev.turboism.plugin.webdavbackup.webdav.RemoteBackupEntry;
import dev.turboism.plugin.webdavbackup.webdav.WebDavConfig;
import dev.turboism.plugin.webdavbackup.webdav.WebDavSyncTarget;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.config.PluginConfigChangedEvent;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.cubism.backup.BackupArtifactHandle;
import dev.turboism.sdk.cubism.backup.BackupCompletedEvent;
import dev.turboism.sdk.cubism.backup.BackupLifecycleEvent;
import dev.turboism.sdk.cubism.backup.EditorAutoBackupService;
import dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.sdk.plugin.AbstractTurboismPlugin;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.task.PluginTaskKind;
import dev.turboism.sdk.task.PluginTaskPriority;
import dev.turboism.sdk.task.PluginTaskRequest;
import dev.turboism.sdk.task.TaskId;
import dev.turboism.sdk.task.TaskSubmission;
import dev.turboism.sdk.ui.DialogRequest;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.settings.SettingsContribution;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * WebDAV auto-backup sync plugin: subscribes to {@link BackupCompletedEvent}
 * and uploads the new backup artifacts through the JDK-only
 * {@link WebDavSyncTarget}; observes model/animation saves and triggers the
 * save-triggered backup through {@link EditorAutoBackupService#backupAfterSave};
 * and contributes the endpoint settings to the shared Plugin Settings window.
 * The connection check stays available as the
 * {@code backup.webdav.test-connection} command. Configuration comes from
 * {@code backup/webdav.cfg}; credentials are never written to logs.
 */
public final class BackupPlugin extends AbstractTurboismPlugin {

    static final String OPEN_WINDOW_ACTION_ID = "backup.webdav.open-window";
    static final String TEST_CONNECTION_ACTION_ID = "backup.webdav.test-connection";
    static final String CONNECTION_DIALOG_ID = "backup.webdav.test-connection.result";
    static final String STATUS_NOTIFICATION_ID = "webdav-backup.sync-error";
    static final String RESTORED_SUBDIR = "restored";

    /** Creates the plugin. */
    public BackupPlugin() {
        final PluginHost pluginHost = new PluginHost();
        this.uploadCoordinator = new WebDavUploadCoordinator(
                pluginHost, syncHistory, pendingTempArtifacts, scannedArtifacts, uploadSequence);
        this.windowCoordinator =
                new WebDavBackupWindowCoordinator(pluginHost, syncHistory, uploadSequence, RESTORED_SUBDIR);
        this.directoryWatcher = new AutoBackupDirectoryWatcher(
                this::currentContext,
                () -> triggerMode == WebDavConfig.RemoteTrigger.AUTO_BACKUP_SYNC,
                this::submitAutoBackupScan,
                workerSequence);
    }

    private final WebDavSettingsBinding binding = new WebDavSettingsBinding();
    private final WebDavSyncHistory syncHistory = new WebDavSyncHistory();
    private volatile WebDavSyncTarget target;
    private volatile boolean enabled;
    private volatile WebDavConfig lastSavedConfig;
    private volatile WebDavConfig.RemoteTrigger triggerMode = WebDavConfig.RemoteTrigger.SAVE_TRIGGERED;
    private final Set<BackupArtifactHandle> pendingTempArtifacts = ConcurrentHashMap.newKeySet();
    private final Set<String> scannedArtifacts = ConcurrentHashMap.newKeySet();
    private final AtomicLong uploadSequence = new AtomicLong();
    private final AtomicLong refreshGeneration = new AtomicLong();
    volatile Runnable refreshCallbackHook;

    /**
     * Plugin-scoped worker lifecycle: every reader and scanner thread
     * the plugin ever spawns lives on one of these executors, created in
     * {@link #enable()} and shut down (with a bounded wait) in
     * {@link #disable()}. No thread survives a plugin disable, so a reload can
     * never leave the old plugin classloader pinned behind live workers.
     */
    private final Object workersLock = new Object();

    /** Serial background queue for event- and WatchService-triggered auto-backup scans. */
    private java.util.concurrent.ExecutorService scanExecutor;

    /** Blocking upload work: publisher drains and HTTP client dependent tasks. */
    private java.util.concurrent.ExecutorService uploadWorkers;

    /**
     * Bounded parallel batch upload dispatch pool, kept separate from
     * {@link #uploadWorkers} so concurrent {@code client.send()} calls cannot
     * deadlock waiting for body-drain threads.
     */
    private java.util.concurrent.ExecutorService batchUploadWorkers;

    /** Set while the worker executors are stopped; guards late rebuilds. */
    private boolean workersShutdown = true;

    private final AtomicLong workerSequence = new AtomicLong();
    private final WebDavUploadCoordinator uploadCoordinator;
    private final WebDavBackupWindowCoordinator windowCoordinator;
    private final AutoBackupDirectoryWatcher directoryWatcher;

    /** Bound on concurrent artifact uploads per batch. */
    static final int MAX_CONCURRENT_UPLOADS = 4;

    /** Bound on draining the plugin worker executors during disable(). */
    static final long WORKER_SHUTDOWN_BOUND_MILLIS = 5_000L;

    @Override
    public void init(final PluginContext context) {
        super.init(context);
        windowCoordinator.bindUiRuntime(context.uiScheduler(), context.logger());
        context.disposableScope().register(windowCoordinator::disposeWindow);
        binding.init(context.config()).whenComplete((result, failure) -> {
            if (result == ConfigBindingResult.APPLIED) {
                context.logger().info("WebDAV backup sync binding initialized");
                // The binding may have been enabled (and refreshTarget() raced)
                // before the async registerSchema completed; rebuild the target now.
                if (enabled) {
                    refreshTarget();
                }
            } else {
                context.logger()
                        .warn("WebDAV backup sync binding unavailable: "
                                + (failure == null ? result : failure.getClass().getSimpleName()));
            }
        });
    }

    @Override
    public void enable() {
        super.enable();
        try {
            startWorkers();
            binding.enable();
            enabled = true;
            refreshTarget();
            registerSettingsAndAction();
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: DisposableScope.close cleans up and rethrows fatal failure with priority
            try (DisposableScope rollback = new DisposableScope()) {
                rollback.register(this::disable);
                rollback.register(() -> {
                    throw failure;
                });
            } catch (Exception rollbackFailure) {
                if (rollbackFailure instanceof RuntimeException runtime) throw runtime;
                throw new IllegalStateException("WebDAV backup startup rollback failed", rollbackFailure);
            }
        }
    }

    @Override
    public void disable() {
        enabled = false;
        binding.disable();
        synchronized (this) {
            refreshGeneration.incrementAndGet();
            target = null;
            lastSavedConfig = null;
        }
        directoryWatcher.stop();
        uploadCoordinator.cleanupPendingTempArtifacts();
        syncHistory.clearRetryHandles();
        try (DisposableScope cleanup = new DisposableScope()) {
            cleanup.register(windowCoordinator::disposeWindow);
            cleanup.register(this::shutdownWorkers);
            cleanup.register(super::disable);
        } catch (Exception failure) {
            if (failure instanceof RuntimeException runtime) throw runtime;
            throw new IllegalStateException("WebDAV backup plugin disable failed", failure);
        }
    }

    @Override
    public void shutdown() {
        try (DisposableScope cleanup = new DisposableScope()) {
            cleanup.register(super::shutdown);
            cleanup.register(binding::shutdown);
            cleanup.register(this::disable);
        } catch (Exception failure) {
            if (failure instanceof RuntimeException runtime) throw runtime;
            throw new IllegalStateException("WebDAV backup plugin shutdown failed", failure);
        }
    }

    /**
     * Rebuilds the sync target from the bound config (fail closed when
     * unavailable). A null config means the binding is not initialized yet
     * (async registerSchema) or broken: target initialization is event-driven
     * via the {@link WebDavSettingsBinding#init} completion callback,
     * {@link #onPluginConfigChanged(PluginConfigChangedEvent)}, and window
     * settings save callbacks.
     */
    void refreshTarget() {
        final PluginContext current = currentContext();
        if (current == null || !enabled) {
            return;
        }
        final PluginLogger logger = current.logger();
        final long generation = refreshGeneration.incrementAndGet();
        final boolean bindingInitialized = binding.isInitialized();
        final CompletionStage<WebDavConfig> read = binding.read();
        read.whenComplete((config, failure) -> {
            final Runnable hook = refreshCallbackHook;
            if (hook != null) {
                hook.run();
            }
            if (!enabled || currentContext() != current) {
                return;
            }
            if (config == null) {
                synchronized (this) {
                    if (!enabled || currentContext() != current || refreshGeneration.get() != generation) {
                        return;
                    }
                    target = null;
                }
                if (failure != null) {
                    logger.warn("WEBDAV_TARGET_UNAVAILABLE reason="
                            + failure.getClass().getSimpleName());
                } else if (bindingInitialized) {
                    logger.warn("WEBDAV_TARGET_UNAVAILABLE reason=invalid-or-unavailable");
                }
                return;
            }
            final WebDavConfig previousConfig;
            synchronized (this) {
                if (!enabled || currentContext() != current || refreshGeneration.get() != generation) {
                    return;
                }
                if (target != null && Objects.equals(lastSavedConfig, config)) {
                    return;
                }
                final WebDavSyncTarget built = buildTarget(config);
                if (built == null) {
                    return; // the plugin workers are stopped — nothing can upload
                }
                previousConfig = lastSavedConfig;
                target = built;
                lastSavedConfig = config;
            }
            logger.info("WEBDAV_TARGET_READY url=" + sanitizedUrl(config)
                    + " remotePath=" + config.remotePath()
                    + " enabled=" + config.enabled());
            syncTriggerMode(config, previousConfig);
        });
    }

    boolean hasActiveTarget() {
        return target != null;
    }

    /**
     * Shared target construction with the put-ok/error diagnostics routing.
     * Returns {@code null} when the plugin workers are stopped — a late
     * target rebuild after disable() must degrade to the unavailable path
     * instead of resurrecting threads.
     */
    private WebDavSyncTarget buildTarget(final WebDavConfig config) {
        final java.util.concurrent.ExecutorService workers = uploadWorkers();
        if (workers == null) {
            return null;
        }
        final PluginLogger logger = requireContext().logger();
        return new WebDavSyncTarget(
                config,
                reason -> {
                    if (reason.startsWith("webdav:put-ok")
                            || reason.startsWith("webdav:get-ok")
                            || reason.startsWith("webdav:list-ok")) {
                        logger.info("webdav-sync " + reason);
                    } else {
                        logger.warn("webdav-sync " + reason);
                    }
                },
                workers);
    }

    /**
     * The plugin-scoped upload reader executor: its threads drain
     * {@link dev.turboism.plugin.webdavbackup.webdav.BoundedInputStreamBodyPublisher}
     * chunks and run the HTTP client's dependent work, and they only ever exist
     * while the plugin is enabled. {@code null} once the workers are stopped.
     */
    private java.util.concurrent.ExecutorService uploadWorkers() {
        synchronized (workersLock) {
            if (workersShutdown) {
                return null;
            }
            if (uploadWorkers == null || uploadWorkers.isShutdown()) {
                uploadWorkers = java.util.concurrent.Executors.newFixedThreadPool(
                        2, runnable -> workerThread(runnable, "webdav-upload-reader-"));
            }
            return uploadWorkers;
        }
    }

    /**
     * The plugin-scoped batch upload dispatch executor: runs concurrent
     * per-artifact {@link WebDavSyncTarget#sync} calls on daemon threads
     * separate from {@link #uploadWorkers}. {@code null} once stopped.
     */
    private java.util.concurrent.ExecutorService batchUploadWorkers() {
        synchronized (workersLock) {
            if (workersShutdown) {
                return null;
            }
            if (batchUploadWorkers == null || batchUploadWorkers.isShutdown()) {
                batchUploadWorkers = java.util.concurrent.Executors.newFixedThreadPool(
                        MAX_CONCURRENT_UPLOADS, runnable -> workerThread(runnable, "webdav-upload-dispatch-"));
            }
            return batchUploadWorkers;
        }
    }

    private Thread workerThread(final Runnable runnable, final String namePrefix) {
        final Thread thread = new Thread(runnable, namePrefix + workerSequence.incrementAndGet());
        thread.setDaemon(true);
        return thread;
    }

    private void startWorkers() {
        synchronized (workersLock) {
            workersShutdown = false;
            if (scanExecutor == null || scanExecutor.isShutdown()) {
                scanExecutor = java.util.concurrent.Executors.newSingleThreadExecutor(
                        runnable -> workerThread(runnable, "turboism-webdav-tasks-"));
            }
            if (uploadWorkers == null || uploadWorkers.isShutdown()) {
                uploadWorkers = java.util.concurrent.Executors.newFixedThreadPool(
                        2, runnable -> workerThread(runnable, "webdav-upload-reader-"));
            }
            if (batchUploadWorkers == null || batchUploadWorkers.isShutdown()) {
                batchUploadWorkers = java.util.concurrent.Executors.newFixedThreadPool(
                        MAX_CONCURRENT_UPLOADS, runnable -> workerThread(runnable, "webdav-upload-dispatch-"));
            }
        }
    }

    /**
     * Interrupts and joins the plugin worker executors within a bounded wait.
     * In-flight publisher drains exit as soon as their current chunk finishes
     * because the interrupted {@code client.send} cancels the subscription.
     */
    private void shutdownWorkers() {
        final java.util.concurrent.ExecutorService scanner;
        final java.util.concurrent.ExecutorService dispatch;
        final java.util.concurrent.ExecutorService workers;
        synchronized (workersLock) {
            workersShutdown = true;
            scanner = scanExecutor;
            scanExecutor = null;
            dispatch = batchUploadWorkers;
            batchUploadWorkers = null;
            workers = uploadWorkers;
            uploadWorkers = null;
        }
        if (scanner != null) {
            scanner.shutdownNow();
        }
        if (dispatch != null) {
            for (Runnable dropped : dispatch.shutdownNow()) {
                if (dropped instanceof java.util.concurrent.Future<?> pending) {
                    pending.cancel(false);
                }
            }
        }
        if (workers != null) {
            workers.shutdownNow();
        }
        final long deadlineNanos =
                System.nanoTime() + java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(WORKER_SHUTDOWN_BOUND_MILLIS);
        awaitTerminationBounded(scanner, deadlineNanos);
        awaitTerminationBounded(dispatch, deadlineNanos);
        awaitTerminationBounded(workers, deadlineNanos);
    }

    private void awaitTerminationBounded(
            final java.util.concurrent.ExecutorService executor, final long deadlineNanos) {
        if (executor == null) {
            return;
        }
        final long remainingNanos = Math.max(0L, deadlineNanos - System.nanoTime());
        try {
            if (!executor.awaitTermination(remainingNanos, java.util.concurrent.TimeUnit.NANOSECONDS)) {
                final PluginContext active = currentContext();
                if (active != null) {
                    active.logger().warn("WEBDAV_WORKER_SHUTDOWN_TIMEOUT");
                }
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /** URL without credentials: scheme + host + port + path only (never userinfo). */
    private static String sanitizedUrl(final WebDavConfig config) {
        final java.net.URI uri = config.url();
        final StringBuilder url = new StringBuilder();
        if (uri.getScheme() != null) {
            url.append(uri.getScheme()).append("://");
        }
        if (uri.getHost() != null) {
            url.append(uri.getHost());
        }
        if (uri.getPort() > 0) {
            url.append(':').append(uri.getPort());
        }
        if (uri.getPath() != null) {
            url.append(uri.getPath());
        }
        return url.toString();
    }

    /**
     * Save-triggered backup: hands the saved snapshot to the runtime
     * coordinator (host dirty condition bypassed, per-document 2s debounce,
     * host calls on the host thread). Never blocks the save callback and never
     * throws into the hook dispatcher.
     */
    private void backupAfterSave(final ProjectContentSnapshot saved) {
        final PluginContext callbackContext = currentContext();
        if (callbackContext == null || !enabled || triggerMode != WebDavConfig.RemoteTrigger.SAVE_TRIGGERED) {
            return; // AUTO_BACKUP_SYNC: the scanner owns the upload path
        }
        try {
            callbackContext
                    .services()
                    .require(EditorAutoBackupService.class)
                    .backupAfterSave(saved)
                    .whenComplete((event, failure) -> {
                        if (!enabled || currentContext() != callbackContext) {
                            return;
                        }
                        if (failure != null) {
                            final Throwable cause = failure instanceof java.util.concurrent.CompletionException ce
                                            && ce.getCause() != null
                                    ? ce.getCause()
                                    : failure;
                            callbackContext
                                    .logger()
                                    .warn("SAVE_BACKUP_FAILED "
                                            + cause.getClass().getSimpleName()
                                            + " doc=" + saved.name()
                                            + " path="
                                            + saved.filePath()
                                                    .map(Path::toString)
                                                    .orElse("")
                                            + " message=" + (cause.getMessage() == null ? "" : cause.getMessage()));
                            final String friendlyReason =
                                    WebDavErrorMapper.toUserMessage(callbackContext.localization(), cause);
                            syncHistory.recordFailure(saved.name(), 0L, friendlyReason, null);
                            notifyFailureStatus(callbackContext, saved.name());
                        } else if (event != null) {
                            for (BackupArtifactHandle artifact : event.artifacts()) {
                                if (artifact.temporary()) {
                                    pendingTempArtifacts.add(artifact);
                                }
                            }
                            submitUpload(callbackContext, event.artifacts());
                            callbackContext
                                    .logger()
                                    .info("BACKUP_AFTER_SAVE_OK files="
                                            + event.artifacts().size());
                        }
                    });
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (RuntimeException | Error failure) {
            final PluginContext activeContext = currentContext();
            if (activeContext != null) {
                activeContext
                        .logger()
                        .warn("SAVE_BACKUP_UNAVAILABLE " + failure.getClass().getSimpleName());
            }
        }
    }

    /**
     * Registers the connection-check command and contributes the endpoint
     * controls to the shared Plugin Settings window. Both registrations live in
     * the plugin disposal scope, so disabling the plugin withdraws them.
     */
    private void registerSettingsAndAction() {
        final PluginContext active = requireContext();
        final UiHostCapabilityService ui = uiHost(active);
        if (ui == null) {
            active.logger().warn("WEBDAV_SETTINGS_UNAVAILABLE reason=ui-host");
            return;
        }
        final Registration openWindowAction = active.actions()
                .register(OPEN_WINDOW_ACTION_ID, new ActionRegistry.Action() {
                    @Override
                    public String id() {
                        return OPEN_WINDOW_ACTION_ID;
                    }

                    @Override
                    public String label() {
                        return active.localization().text("action.open-window", "WebDAV Backup");
                    }

                    @Override
                    public Consumer<ActionRegistry.ActionContext> handler() {
                        return ignored -> openBackupWindow();
                    }
                });
        disposalScope().register(openWindowAction);
        final Registration action = active.actions().register(TEST_CONNECTION_ACTION_ID, new ActionRegistry.Action() {
            @Override
            public String id() {
                return TEST_CONNECTION_ACTION_ID;
            }

            @Override
            public String label() {
                return active.localization().text("settings.test-connection", "Test WebDAV connection");
            }

            @Override
            public Consumer<ActionRegistry.ActionContext> handler() {
                return ignored -> testConnection(ui);
            }
        });
        disposalScope().register(action);
        for (SettingsContribution contribution :
                WebDavSettingsContribution.build(active.localization(), active.config())) {
            disposalScope().register(ui.contributeSettings(contribution));
        }
    }

    /**
     * Opens (or brings to front) the plugin-owned {@link WebDavBackupWindow}.
     * Fails closed in headless JVMs and rejects stale opens across disable/reload.
     */
    void openBackupWindow() {
        windowCoordinator.openBackupWindow();
    }

    /**
     * Lists remote backup snapshots from {@code candidate} on the long-running
     * task lane and invokes {@code onResult} with sorted entries or a localized
     * error message.
     */
    void listRemoteBackups(final WebDavConfig candidate, final Consumer<WebDavBackupWindow.RemoteListResult> onResult) {
        windowCoordinator.listRemoteBackups(candidate, onResult);
    }

    /**
     * Downloads {@code entry} from {@code candidate} on the long-running task
     * lane into the plugin's {@code restored} data directory as a
     * non-destructive copy, then opens that directory in the host file manager
     * when available.
     */
    void restoreRemoteBackup(
            final WebDavConfig candidate,
            final RemoteBackupEntry entry,
            final Consumer<WebDavBackupWindow.RestoreResult> onResult) {
        windowCoordinator.restoreRemoteBackup(candidate, entry, onResult);
    }

    /**
     * Opens the plugin's local {@code restored} directory in the host file manager.
     *
     * @return result indicating whether the directory was opened, along with the resolved directory path
     */
    WebDavBackupWindow.OpenDirectoryResult openRestoredDirectory() {
        return windowCoordinator.openRestoredDirectory();
    }

    /**
     * Probes {@code candidate} on the long-running task lane and invokes
     * {@code onResult} with a plain-language localized outcome.
     */
    void probeConnection(final WebDavConfig candidate, final Consumer<WebDavBackupWindow.ProbeResult> onResult) {
        windowCoordinator.probeConnection(candidate, onResult);
    }

    /** Retries a single failed sync event by id. */
    void retrySyncEvent(final long eventId) {
        uploadCoordinator.retrySyncEvent(eventId);
    }

    /** Retries all failed sync events (non-temporary retained handles, or current auto-backup list). */
    void retryFailedEvents() {
        uploadCoordinator.retryFailedEvents();
    }

    WebDavSyncHistory syncHistory() {
        return syncHistory;
    }

    WebDavBackupWindow backupWindowForTests() {
        return windowCoordinator.backupWindowForTests();
    }

    /** Alerts the user in the host status bar when a backup or upload fails. Never logs or displays credentials. */
    private void notifyFailureStatus(final PluginContext active, final String fileName) {
        if (active == null) {
            return;
        }
        final UiHostCapabilityService ui = uiHost(active);
        if (ui == null) {
            return;
        }
        final String displayName = fileName == null || fileName.isBlank() ? "backup" : fileName;
        final String message = active.localization().format("status.backup-failed", displayName);
        try {
            ui.notifyStatus(new StatusNotification(STATUS_NOTIFICATION_ID, "ERROR", message));
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (RuntimeException | Error failure) {
            active.logger()
                    .warn("WEBDAV_STATUS_NOTIFY_FAILED " + failure.getClass().getSimpleName());
        }
    }

    /** The runtime UI host, or {@code null} when this runtime contributes no settings surface. */
    private static UiHostCapabilityService uiHost(final PluginContext active) {
        try {
            return active.services()
                    .find(UiHostCapabilityService.class)
                    .filter(UiHostCapabilityService::isAvailable)
                    .orElse(null);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    /**
     * Probes the saved endpoint on the long-task lane and reports the outcome
     * through a runtime-rendered dialog. The check never blocks the action
     * caller and never renders credentials.
     */
    void testConnection(final UiHostCapabilityService ui) {
        final PluginContext active = currentContext();
        if (active == null || ui == null) {
            return;
        }
        final TaskSubmission submission = active.tasks()
                .submit(new PluginTaskRequest(
                        new TaskId("webdav-verify-" + uploadSequence.incrementAndGet()),
                        PluginTaskKind.LONG_RUNNING,
                        PluginTaskPriority.NORMAL,
                        token -> reportConnectionTest(active, ui, describeConnection(active))));
        if (!submission.accepted()) {
            active.logger()
                    .warn("WEBDAV_VERIFY_REJECTED reason="
                            + submission.rejectionReason().map(Enum::name).orElse("UNKNOWN"));
        }
    }

    private void reportConnectionTest(final PluginContext active, final UiHostCapabilityService ui, final String body) {
        try {
            ui.openDialog(new DialogRequest(
                    CONNECTION_DIALOG_ID, active.localization().text("settings.test-connection"), body));
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (RuntimeException | Error failure) {
            active.logger()
                    .warn("WEBDAV_VERIFY_DIALOG_FAILED " + failure.getClass().getSimpleName());
        }
    }

    /** Runs the endpoint probe and returns the localized outcome text. */
    private String describeConnection(final PluginContext active) {
        final WebDavConfig probe;
        try {
            probe = binding.read().toCompletableFuture().join();
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (RuntimeException | Error failure) {
            return active.localization().text("settings.test-result.unavailable");
        }
        if (probe == null) {
            return active.localization().text("settings.test-result.unavailable");
        }
        try (WebDavSyncTarget probeTarget =
                new WebDavSyncTarget(probe, reason -> active.logger().warn("webdav-verify " + reason))) {
            probeTarget.verify();
            return active.localization().text("settings.test-result.connected");
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (RuntimeException | Error failure) {
            final String reason = WebDavErrorMapper.toUserMessage(active.localization(), failure);
            return active.localization().format("settings.test-result.failed", reason);
        }
    }

    /**
     * Observes completed backups and triggers uploads in AUTO_BACKUP_SYNC mode.
     *
     * @param event the event
     */
    @SubscribeEvent
    public void onBackupCompleted(final BackupCompletedEvent event) {
        if (triggerMode == WebDavConfig.RemoteTrigger.SAVE_TRIGGERED) {
            requireContext()
                    .logger()
                    .info("BACKUP_COMPLETED artifacts=" + event.artifacts().size());
        } else if (triggerMode == WebDavConfig.RemoteTrigger.AUTO_BACKUP_SYNC && enabled) {
            submitAutoBackupScan();
        }
    }

    /**
     * Uploads the artifacts the runtime coordinator discovered for one backup pass.
     *
     * <p>The runtime publishes this as soon as the pass produced artifacts, so the plugin no longer
     * waits for the next blind directory scan. Artifacts the plugin already uploaded are skipped by
     * {@link #scannedArtifacts}, so an overlapping scan cannot upload one artifact twice.</p>
     *
     * @param event the event
     */
    @SubscribeEvent
    public void onBackupLifecycle(final BackupLifecycleEvent event) {
        if (!enabled || !(event instanceof BackupLifecycleEvent.On discovered)) {
            return;
        }
        final List<BackupArtifactHandle> handles = currentArtifactHandles();
        if (handles.isEmpty()) {
            return;
        }
        final List<BackupArtifactHandle> fresh = handles.stream()
                .filter(handle -> scannedArtifacts.add(
                        handle.artifact().fileName() + ":" + handle.artifact().sizeBytes()))
                .sorted(java.util.Comparator.comparing(
                        handle -> handle.artifact().fileName()))
                .toList();
        if (fresh.isEmpty()) {
            return;
        }
        submitUpload(requireContext(), fresh);
    }

    /**
     * Records the config document one write changed, so the plugin can re-read its endpoint when
     * another writer altered the same document.
     *
     * @param event the event
     */
    @SubscribeEvent
    public void onPluginConfigChanged(final PluginConfigChangedEvent event) {
        if (!(event instanceof PluginConfigChangedEvent.After after) || !after.succeeded()) {
            return;
        }
        if (!WebDavConfigSchema.CONFIG_PATH.equals(after.documentPath())) {
            return;
        }
        refreshTarget();
    }

    /**
     * Observes model and animation file saves to trigger save-triggered backups.
     *
     * @param event the project file lifecycle event
     */
    @SubscribeEvent
    public void onProjectFileLifecycle(final ProjectFileLifecycleEvent event) {
        if (!(event instanceof ProjectFileLifecycleEvent.On on)) {
            return;
        }
        if (on.operation().operation() != ProjectFileOperationType.SAVE) {
            return;
        }
        final ProjectContentKind kind = on.operation().kind();
        if (kind == ProjectContentKind.MODEL || kind == ProjectContentKind.ANIMATION) {
            backupAfterSave(on.content());
        }
    }

    /**
     * Reports whether a pre-write veto applies to this plugin's endpoint document.
     *
     * <p>The guard keeps the cancellable contract visible to this consumer: a veto from any
     * observer of {@link PluginConfigChangedEvent.Before} prevents the endpoint write.</p>
     */
    static boolean isCancelledWrite(final CancellableEvent pendingWrite) {
        return Objects.requireNonNull(pendingWrite, "pendingWrite").isCancelled();
    }

    /** Reads the artifacts the runtime currently exposes through the auto-backup service. */
    private List<BackupArtifactHandle> currentArtifactHandles() {
        return uploadCoordinator.currentArtifactHandles();
    }

    private void submitUpload(final PluginContext active, final List<BackupArtifactHandle> artifacts) {
        uploadCoordinator.submitUpload(active, artifacts);
    }

    private WebDavSyncTarget resolveOrRebuildTarget(final PluginContext ctx) {
        WebDavSyncTarget active = target;
        if (active == null && lastSavedConfig != null) {
            synchronized (this) {
                if (target == null) {
                    target = buildTarget(lastSavedConfig);
                    ctx.logger()
                            .info("WEBDAV_TARGET_LAZY_REBUILT url="
                                    + sanitizedUrl(lastSavedConfig)
                                    + " remotePath=" + lastSavedConfig.remotePath()
                                    + " enabled=" + lastSavedConfig.enabled());
                }
                active = target;
            }
        }
        return active;
    }

    /** Applies the trigger mode from the active config and (re)starts/stopping the scanner. */
    private void syncTriggerMode(final WebDavConfig config, final WebDavConfig previousConfig) {
        final WebDavConfig.RemoteTrigger previousTrigger = triggerMode;
        triggerMode = config.remoteTrigger();
        requireContext().logger().info("WEBDAV_TRIGGER_MODE mode=" + triggerMode.name());
        if (triggerMode == WebDavConfig.RemoteTrigger.AUTO_BACKUP_SYNC) {
            final boolean resetDedup = previousConfig == null
                    || previousTrigger != WebDavConfig.RemoteTrigger.AUTO_BACKUP_SYNC
                    || !sameUploadDestination(previousConfig, config);
            startScanner(resetDedup);
        } else {
            directoryWatcher.stop();
        }
    }

    private static boolean sameUploadDestination(final WebDavConfig first, final WebDavConfig second) {
        return Objects.equals(first.url(), second.url())
                && Objects.equals(first.remotePath(), second.remotePath())
                && Objects.equals(first.username(), second.username());
    }

    // Preserve active watch and dedup state when refreshTarget repeats for the same upload destination.
    private void startScanner(final boolean resetDedup) {
        final Path backupDir = directoryWatcher.resolveHostBackupDir();
        if (!resetDedup && directoryWatcher.isWatching(backupDir)) {
            return;
        }
        directoryWatcher.stop();
        if (resetDedup) {
            scannedArtifacts.clear();
        }
        // Subscribe to directory events BEFORE running the single startup reconciliation pass
        // so artifacts written concurrently during startup are never missed.
        if (backupDir != null) {
            directoryWatcher.start(backupDir);
        }
        submitAutoBackupScan();
    }

    private void submitAutoBackupScan() {
        final java.util.concurrent.ExecutorService executor;
        synchronized (workersLock) {
            executor = workersShutdown ? null : scanExecutor;
        }
        if (executor == null) {
            return;
        }
        try {
            executor.execute(this::scanPeriod);
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // Plugin is shutting down; ignore late event-triggered scan.
        }
    }

    record WatchRegistration(java.nio.file.WatchService watchService, java.nio.file.WatchKey watchKey) {}

    WatchRegistration registerWatchDirectory(final Path directory) {
        final AutoBackupDirectoryWatcher.WatchRegistration registration =
                directoryWatcher.registerWatchDirectory(directory);
        return registration == null
                ? null
                : new WatchRegistration(registration.watchService(), registration.watchKey());
    }

    /** One scanner pass; runs on the plugin's scan worker thread. */
    private void scanPeriod() {
        try {
            scanOnce();
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (RuntimeException | Error failure) {
            requireContext()
                    .logger()
                    .warn("WEBDAV_AUTO_SCAN_FAILED " + failure.getClass().getSimpleName());
        }
    }

    /** Uploads new {@code _backup*.cmo3} host artifacts (dedup by name+size); never deletes them. */
    void scanOnce() {
        final WebDavSyncTarget active = target;
        final PluginContext ctx = currentContext();
        if (active == null || ctx == null) {
            return;
        }
        final List<BackupArtifactHandle> fresh =
                ctx.services().require(EditorAutoBackupService.class).artifacts().stream()
                        .filter(artifact -> artifact.fileName().contains("_backup"))
                        .filter(artifact -> artifact.fileName().endsWith(".cmo3"))
                        .filter(artifact -> artifact.sizeBytes() > 0
                                && scannedArtifacts.add(artifact.fileName() + ":" + artifact.sizeBytes()))
                        .sorted(java.util.Comparator.comparing(BackupArtifactHandle::fileName))
                        .toList();
        final boolean syncEnabled = lastSavedConfig == null || lastSavedConfig.enabled();
        uploadCoordinator.uploadBatch(ctx, active, fresh, syncEnabled);
    }

    boolean isEnabled() {
        return enabled;
    }

    private PluginContext currentContext() {
        try {
            return context();
        } catch (IllegalStateException e) {
            return null;
        }
    }

    private PluginContext requireContext() {
        return context();
    }

    private final class PluginHost implements WebDavUploadCoordinator.Host, WebDavBackupWindowCoordinator.Host {
        @Override
        public boolean isEnabled() {
            return enabled;
        }

        @Override
        public PluginContext currentContext() {
            return BackupPlugin.this.currentContext();
        }

        @Override
        public PluginContext requireContext() {
            return BackupPlugin.this.requireContext();
        }

        @Override
        public WebDavSyncTarget resolveOrRebuildTarget(final PluginContext ctx) {
            return BackupPlugin.this.resolveOrRebuildTarget(ctx);
        }

        @Override
        public boolean isSyncEnabled() {
            return lastSavedConfig == null || lastSavedConfig.enabled();
        }

        @Override
        public java.util.concurrent.ExecutorService batchUploadWorkers() {
            return BackupPlugin.this.batchUploadWorkers();
        }

        @Override
        public void notifyFailureStatus(final PluginContext active, final String fileName) {
            BackupPlugin.this.notifyFailureStatus(active, fileName);
        }

        @Override
        public void refreshTarget() {
            BackupPlugin.this.refreshTarget();
        }

        @Override
        public void retrySyncEvent(final long eventId) {
            BackupPlugin.this.retrySyncEvent(eventId);
        }

        @Override
        public void retryFailedEvents() {
            BackupPlugin.this.retryFailedEvents();
        }

        @Override
        public UiHostCapabilityService uiHost(final PluginContext active) {
            return BackupPlugin.uiHost(active);
        }
    }
}
