package dev.turboism.plugin.webdavbackup;

import dev.turboism.plugin.webdavbackup.application.ConfigBindingResult;
import dev.turboism.plugin.webdavbackup.application.RemoteBackupRestoreWriter;
import dev.turboism.plugin.webdavbackup.application.WebDavConfigSchema;
import dev.turboism.plugin.webdavbackup.application.WebDavConfigWriter;
import dev.turboism.plugin.webdavbackup.application.WebDavErrorMapper;
import dev.turboism.plugin.webdavbackup.application.WebDavSettingsBinding;
import dev.turboism.plugin.webdavbackup.application.WebDavSettingsContribution;
import dev.turboism.plugin.webdavbackup.application.WebDavSyncEvent;
import dev.turboism.plugin.webdavbackup.application.WebDavSyncHistory;
import dev.turboism.plugin.webdavbackup.ui.WebDavBackupWindow;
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
import dev.turboism.sdk.storage.StoragePath;
import dev.turboism.sdk.storage.StorageRoot;
import dev.turboism.sdk.task.PluginTaskKind;
import dev.turboism.sdk.task.PluginTaskPriority;
import dev.turboism.sdk.task.PluginTaskRequest;
import dev.turboism.sdk.task.TaskId;
import dev.turboism.sdk.task.TaskSubmission;
import dev.turboism.sdk.ui.DialogRequest;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.settings.SettingsContribution;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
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

    /** Immutable target-rebuild retry delays, in attempt order.
     * @param delays positive retry delays
     */
    public record RetryPolicy(List<Duration> delays) {
        public RetryPolicy {
            delays = List.copyOf(delays);
            if (delays.isEmpty() || delays.stream().anyMatch(delay -> delay.isNegative() || delay.isZero())) {
                throw new IllegalArgumentException("retry delays must be positive and nonempty");
            }
        }
    }

    private final RetryPolicy retryPolicy;

    /** Creates the plugin with the standard five bounded retries. */
    public BackupPlugin() {
        this(DEFAULT_RETRY_POLICY);
    }

    /** Creates the plugin with an explicit target-rebuild retry policy. */
    public BackupPlugin(final RetryPolicy retryPolicy) {
        this.retryPolicy = Objects.requireNonNull(retryPolicy, "retryPolicy");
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

    // Window lifecycle state guarded by windowLock (follows plugins/UI_LIFECYCLE.md).
    private final Object windowLock = new Object();
    private UiScheduler cachedUiScheduler;
    private PluginLogger cachedLogger;
    private long windowGeneration;
    private WebDavBackupWindow backupWindow;

    /**
     * Plugin-scoped worker lifecycle: every reader, retry and scanner thread
     * the plugin ever spawns lives on one of these two executors, created in
     * {@link #enable()} and shut down (with a bounded wait) in
     * {@link #disable()}. No thread survives a plugin disable, so a reload can
     * never leave the old plugin classloader pinned behind live workers.
     */
    private final Object workersLock = new Object();

    /** Delays and one-shot background work: target retries and auto-backup reconciliation. */
    private java.util.concurrent.ScheduledExecutorService scheduler;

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

    private final Object watchLock = new Object();
    private java.nio.file.WatchService backupWatchService;
    private Thread backupWatchThread;
    private Path watchedBackupDir;
    private volatile java.util.concurrent.ScheduledFuture<?> retryFuture;
    private final AtomicLong workerSequence = new AtomicLong();

    /** Bound on concurrent artifact uploads per batch. */
    static final int MAX_CONCURRENT_UPLOADS = 4;

    /** Bound on draining the plugin worker executors during disable(). */
    static final long WORKER_SHUTDOWN_BOUND_MILLIS = 5_000L;

    @Override
    public void init(final PluginContext context) {
        super.init(context);
        synchronized (windowLock) {
            cachedUiScheduler = context.uiScheduler();
            cachedLogger = context.logger();
        }
        context.disposableScope().register(this::disposeWindow);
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
            refreshTarget();
            registerSettingsAndAction();
            enabled = true;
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
        target = null;
        lastSavedConfig = null;
        stopScanner();
        cancelTargetRetry();
        cleanupPendingTempArtifacts();
        syncHistory.clearRetryHandles();
        try (DisposableScope cleanup = new DisposableScope()) {
            cleanup.register(this::disposeWindow);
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
     * (async registerSchema) or broken: schedule a bounded retry with backoff
     * so the init/enable race cannot leave the plugin without a target. A
     * Plugin Settings save reaches this path through the runtime's
     * config-changed event, so the persisted endpoint becomes the live target.
     */
    void refreshTarget() {
        final PluginContext current = currentContext();
        if (current == null) {
            return;
        }
        final PluginLogger logger = current.logger();
        final CompletionStage<WebDavConfig> read = binding.read();
        read.whenComplete((config, failure) -> {
            if (config == null) {
                target = null;
                if (failure != null) {
                    logger.warn("WEBDAV_TARGET_UNAVAILABLE reason="
                            + failure.getClass().getSimpleName());
                    return;
                }
                scheduleTargetRetry(logger);
                return;
            }
            // Cancel any pending retry timer so it does not later reset the active scanner dedup state.
            cancelTargetRetry();
            final WebDavConfig previousConfig = lastSavedConfig;
            target = buildTarget(config);
            if (target == null) {
                return; // the plugin workers are stopped — nothing can upload
            }
            lastSavedConfig = config;
            logger.info("WEBDAV_TARGET_READY url=" + sanitizedUrl(config)
                    + " remotePath=" + config.remotePath()
                    + " enabled=" + config.enabled());
            syncTriggerMode(config, previousConfig);
        });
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
            if (scheduler == null || scheduler.isShutdown()) {
                scheduler = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(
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
        final java.util.concurrent.ScheduledExecutorService sched;
        final java.util.concurrent.ExecutorService dispatch;
        final java.util.concurrent.ExecutorService workers;
        synchronized (workersLock) {
            workersShutdown = true;
            sched = scheduler;
            scheduler = null;
            dispatch = batchUploadWorkers;
            batchUploadWorkers = null;
            workers = uploadWorkers;
            uploadWorkers = null;
        }
        if (sched != null) {
            sched.shutdownNow();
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
        awaitTerminationBounded(sched, deadlineNanos);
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

    /** Bounded target-rebuild retry backoff; five attempts, ~15.5s total. */
    private static final RetryPolicy DEFAULT_RETRY_POLICY =
            new RetryPolicy(List.of(500L, 1_000L, 2_000L, 4_000L, 8_000L).stream()
                    .map(Duration::ofMillis)
                    .toList());

    private volatile int targetRetryAttempts;
    private final java.util.concurrent.atomic.AtomicBoolean targetRetryPending =
            new java.util.concurrent.atomic.AtomicBoolean();

    private void scheduleTargetRetry(final PluginLogger logger) {
        if (!targetRetryPending.compareAndSet(false, true)) {
            return; // a retry chain is already scheduled
        }
        final int attempt = targetRetryAttempts;
        if (attempt >= retryPolicy.delays().size()) {
            targetRetryPending.set(false);
            logger.warn("WEBDAV_TARGET_UNAVAILABLE reason=unavailable");
            return;
        }
        targetRetryAttempts = attempt + 1;
        logger.info("WEBDAV_TARGET_RETRY attempt=" + (attempt + 1) + " backoffMs="
                + retryPolicy.delays().get(attempt).toMillis());
        final java.util.concurrent.ScheduledExecutorService sched;
        synchronized (workersLock) {
            sched = workersShutdown ? null : scheduler;
        }
        if (sched == null) {
            targetRetryPending.set(false);
            return;
        }
        try {
            retryFuture = sched.schedule(
                    () -> {
                        targetRetryPending.set(false);
                        if (!enabled || currentContext() == null) {
                            return; // cancelled by disable()/shutdown()
                        }
                        refreshTarget();
                    },
                    retryPolicy.delays().get(attempt).toMillis(),
                    java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.RejectedExecutionException stopped) {
            targetRetryPending.set(false);
        }
    }

    private void cancelTargetRetry() {
        final java.util.concurrent.ScheduledFuture<?> pending = retryFuture;
        retryFuture = null;
        if (pending != null) {
            pending.cancel(false);
        }
        targetRetryAttempts = 0;
        targetRetryPending.set(false);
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
        final long openGeneration;
        final UiScheduler scheduler;
        final PluginLogger logger;
        synchronized (windowLock) {
            if (!enabled) {
                return;
            }
            openGeneration = windowGeneration;
            scheduler = cachedUiScheduler;
            logger = cachedLogger;
        }
        if (GraphicsEnvironment.isHeadless()) {
            if (logger != null) {
                logger.warn("WEBDAV_WINDOW_UNAVAILABLE reason=headless");
            }
            return;
        }
        if (scheduler == null) {
            return;
        }
        scheduler.runOnUiThread(() -> {
            final WebDavBackupWindow current;
            synchronized (windowLock) {
                if (!enabled || windowGeneration != openGeneration) {
                    return;
                }
                final PluginContext ctx = currentContext();
                if (ctx == null) {
                    return;
                }
                if (backupWindow == null) {
                    backupWindow = new WebDavBackupWindow(
                            ctx.localization(), syncHistory, createWindowActions(ctx), scheduler);
                }
                current = backupWindow;
            }
            current.showAndFront();
        });
    }

    private void disposeWindow() {
        final WebDavBackupWindow captured;
        final UiScheduler scheduler;
        final PluginLogger logger;
        synchronized (windowLock) {
            windowGeneration++;
            captured = backupWindow;
            backupWindow = null;
            scheduler = cachedUiScheduler;
            logger = cachedLogger;
        }
        if (captured != null && scheduler != null) {
            if (!scheduler.runUiTeardown(captured::dispose, Duration.ofSeconds(2)) && logger != null) {
                logger.warn("WEBDAV_WINDOW_DISPOSAL_DEFERRED");
            }
        }
    }

    private WebDavBackupWindow.HostActions createWindowActions(final PluginContext ctx) {
        final WebDavConfigWriter writer = new WebDavConfigWriter(ctx.config());
        return new WebDavBackupWindow.HostActions() {
            @Override
            public void loadConfig(final Consumer<WebDavConfig> onLoaded) {
                Objects.requireNonNull(onLoaded, "onLoaded");
                writer.readConfigAsync()
                        .whenComplete((config, failure) -> onLoaded.accept(failure == null ? config : null));
            }

            @Override
            public void saveConfig(
                    final boolean syncEnabled,
                    final String url,
                    final String username,
                    final WebDavConfigWriter.PasswordUpdate passwordUpdate,
                    final String newPassword,
                    final String remotePath,
                    final boolean verifyTls,
                    final WebDavConfig.RemoteTrigger remoteTrigger,
                    final int timeoutSeconds,
                    final Consumer<Boolean> onResult) {
                Objects.requireNonNull(onResult, "onResult");
                writer.saveWindowSettingsAsync(
                                syncEnabled,
                                url,
                                username,
                                passwordUpdate,
                                newPassword,
                                remotePath,
                                verifyTls,
                                remoteTrigger,
                                timeoutSeconds)
                        .whenComplete((saved, failure) -> {
                            final boolean ok = failure == null && Boolean.TRUE.equals(saved);
                            if (ok) {
                                refreshTarget();
                            }
                            onResult.accept(ok);
                        });
            }

            @Override
            public void testConnection(
                    final WebDavConfig candidate, final Consumer<WebDavBackupWindow.ProbeResult> onResult) {
                probeConnection(candidate, onResult);
            }

            @Override
            public void retryEvent(final long eventId) {
                retrySyncEvent(eventId);
            }

            @Override
            public void retryAllFailed() {
                retryFailedEvents();
            }

            @Override
            public void listRemoteBackups(
                    final WebDavConfig candidate, final Consumer<WebDavBackupWindow.RemoteListResult> onResult) {
                BackupPlugin.this.listRemoteBackups(candidate, onResult);
            }

            @Override
            public void restoreRemoteBackup(
                    final WebDavConfig candidate,
                    final RemoteBackupEntry entry,
                    final Consumer<WebDavBackupWindow.RestoreResult> onResult) {
                BackupPlugin.this.restoreRemoteBackup(candidate, entry, onResult);
            }

            @Override
            public WebDavBackupWindow.OpenDirectoryResult openRestoredDirectory() {
                return BackupPlugin.this.openRestoredDirectory();
            }
        };
    }

    /**
     * Lists remote backup snapshots from {@code candidate} on the long-running
     * task lane and invokes {@code onResult} with sorted entries or a localized
     * error message.
     */
    void listRemoteBackups(final WebDavConfig candidate, final Consumer<WebDavBackupWindow.RemoteListResult> onResult) {
        Objects.requireNonNull(candidate, "candidate");
        Objects.requireNonNull(onResult, "onResult");
        final PluginContext active = currentContext();
        if (active == null) {
            onResult.accept(new WebDavBackupWindow.RemoteListResult(false, List.of(), "WebDAV plugin is not active."));
            return;
        }
        final TaskSubmission submission = active.tasks()
                .submit(new PluginTaskRequest(
                        new TaskId("webdav-list-" + uploadSequence.incrementAndGet()),
                        PluginTaskKind.LONG_RUNNING,
                        PluginTaskPriority.NORMAL,
                        token -> {
                            try (WebDavSyncTarget listTarget = new WebDavSyncTarget(
                                    candidate, reason -> active.logger().warn("webdav-list " + reason))) {
                                final List<RemoteBackupEntry> entries = listTarget.listSnapshots();
                                onResult.accept(new WebDavBackupWindow.RemoteListResult(true, entries, ""));
                            } catch (ThreadDeath | VirtualMachineError fatal) {
                                throw fatal;
                            } catch (RuntimeException | Error failure) {
                                onResult.accept(new WebDavBackupWindow.RemoteListResult(
                                        false,
                                        List.of(),
                                        WebDavErrorMapper.toUserMessage(active.localization(), failure)));
                            }
                        }));
        if (!submission.accepted()) {
            active.logger()
                    .warn("WEBDAV_LIST_REJECTED reason="
                            + submission.rejectionReason().map(Enum::name).orElse("UNKNOWN"));
            onResult.accept(new WebDavBackupWindow.RemoteListResult(
                    false,
                    List.of(),
                    active.localization()
                            .text(
                                    "window.status.list-rejected",
                                    "Could not load remote backups right now. Please try again.")));
        }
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
        Objects.requireNonNull(candidate, "candidate");
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(onResult, "onResult");
        final PluginContext active = currentContext();
        if (active == null) {
            onResult.accept(new WebDavBackupWindow.RestoreResult(false, "", "WebDAV plugin is not active."));
            return;
        }
        final TaskSubmission submission = active.tasks()
                .submit(new PluginTaskRequest(
                        new TaskId("webdav-restore-" + uploadSequence.incrementAndGet()),
                        PluginTaskKind.LONG_RUNNING,
                        PluginTaskPriority.NORMAL,
                        token -> {
                            try (WebDavSyncTarget restoreTarget = new WebDavSyncTarget(
                                    candidate, reason -> active.logger().warn("webdav-restore " + reason))) {
                                final Path restoreDir = active.paths().dataDir().resolve(RESTORED_SUBDIR);
                                final String restoreDirText =
                                        restoreDir.toAbsolutePath().normalize().toString();
                                final RemoteBackupRestoreWriter.RestoredCopy restored =
                                        RemoteBackupRestoreWriter.restoreCopy(restoreTarget, entry, restoreDir);
                                active.logger()
                                        .info("WEBDAV_RESTORE_OK file=" + restored.fileName() + " bytes="
                                                + restored.bytesWritten());
                                openRestoredDirectoryQuietly(active);
                                onResult.accept(new WebDavBackupWindow.RestoreResult(
                                        true,
                                        restored.fileName(),
                                        restoreDirText,
                                        active.localization()
                                                .format(
                                                        "window.status.restored-in-dir",
                                                        restored.fileName(),
                                                        restoreDirText)));
                            } catch (ThreadDeath | VirtualMachineError fatal) {
                                throw fatal;
                            } catch (IOException | RuntimeException | Error failure) {
                                active.logger()
                                        .warn("WEBDAV_RESTORE_FAILED "
                                                + failure.getClass().getSimpleName());
                                onResult.accept(new WebDavBackupWindow.RestoreResult(
                                        false, "", WebDavErrorMapper.toUserMessage(active.localization(), failure)));
                            }
                        }));
        if (!submission.accepted()) {
            active.logger()
                    .warn("WEBDAV_RESTORE_REJECTED reason="
                            + submission.rejectionReason().map(Enum::name).orElse("UNKNOWN"));
            onResult.accept(new WebDavBackupWindow.RestoreResult(
                    false,
                    "",
                    active.localization()
                            .text(
                                    "window.status.restore-rejected",
                                    "Could not start backup restore right now. Please try again.")));
        }
    }

    /**
     * Opens the plugin's local {@code restored} directory in the host file manager.
     *
     * @return result indicating whether the directory was opened, along with the resolved directory path
     */
    WebDavBackupWindow.OpenDirectoryResult openRestoredDirectory() {
        final PluginContext active = currentContext();
        if (active == null) {
            return new WebDavBackupWindow.OpenDirectoryResult(false, "", "WebDAV plugin is not active.");
        }
        final Path restoreDir = active.paths().dataDir().resolve(RESTORED_SUBDIR);
        final String restoreDirText = restoreDir.toAbsolutePath().normalize().toString();
        try {
            Files.createDirectories(restoreDir);
        } catch (IOException failure) {
            active.logger()
                    .warn("WEBDAV_RESTORE_CREATE_DIR_FAILED "
                            + failure.getClass().getSimpleName());
            return new WebDavBackupWindow.OpenDirectoryResult(
                    false,
                    restoreDirText,
                    active.localization().format("window.status.open-restored-dir-unavailable", restoreDirText));
        }
        final UiHostCapabilityService ui = uiHost(active);
        if (ui == null) {
            return new WebDavBackupWindow.OpenDirectoryResult(
                    false,
                    restoreDirText,
                    active.localization().format("window.status.open-restored-dir-unavailable", restoreDirText));
        }
        try {
            ui.openDirectory(new StoragePath(StorageRoot.DATA, RESTORED_SUBDIR));
            return new WebDavBackupWindow.OpenDirectoryResult(true, restoreDirText, "");
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (RuntimeException | Error failure) {
            active.logger()
                    .warn("WEBDAV_RESTORE_OPEN_DIR_FAILED " + failure.getClass().getSimpleName());
            return new WebDavBackupWindow.OpenDirectoryResult(
                    false,
                    restoreDirText,
                    active.localization().format("window.status.open-restored-dir-unavailable", restoreDirText));
        }
    }

    private static void openRestoredDirectoryQuietly(final PluginContext active) {
        final UiHostCapabilityService ui = uiHost(active);
        if (ui == null) {
            return;
        }
        try {
            ui.openDirectory(new StoragePath(StorageRoot.DATA, RESTORED_SUBDIR));
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (RuntimeException | Error failure) {
            active.logger()
                    .warn("WEBDAV_RESTORE_OPEN_DIR_FAILED " + failure.getClass().getSimpleName());
        }
    }

    /**
     * Probes {@code candidate} on the long-running task lane and invokes
     * {@code onResult} with a plain-language localized outcome.
     */
    void probeConnection(final WebDavConfig candidate, final Consumer<WebDavBackupWindow.ProbeResult> onResult) {
        Objects.requireNonNull(candidate, "candidate");
        Objects.requireNonNull(onResult, "onResult");
        final PluginContext active = currentContext();
        if (active == null) {
            onResult.accept(new WebDavBackupWindow.ProbeResult(false, "WebDAV plugin is not active."));
            return;
        }
        final TaskSubmission submission = active.tasks()
                .submit(new PluginTaskRequest(
                        new TaskId("webdav-verify-" + uploadSequence.incrementAndGet()),
                        PluginTaskKind.LONG_RUNNING,
                        PluginTaskPriority.NORMAL,
                        token -> {
                            try (WebDavSyncTarget probeTarget = new WebDavSyncTarget(
                                    candidate, reason -> active.logger().warn("webdav-verify " + reason))) {
                                probeTarget.verify();
                                onResult.accept(new WebDavBackupWindow.ProbeResult(
                                        true,
                                        active.localization()
                                                .text(
                                                        "settings.test-result.connected",
                                                        "Connected to the WebDAV server.")));
                            } catch (ThreadDeath | VirtualMachineError fatal) {
                                throw fatal;
                            } catch (RuntimeException | Error failure) {
                                onResult.accept(new WebDavBackupWindow.ProbeResult(
                                        false, WebDavErrorMapper.toUserMessage(active.localization(), failure)));
                            }
                        }));
        if (!submission.accepted()) {
            active.logger()
                    .warn("WEBDAV_VERIFY_REJECTED reason="
                            + submission.rejectionReason().map(Enum::name).orElse("UNKNOWN"));
            onResult.accept(new WebDavBackupWindow.ProbeResult(
                    false,
                    active.localization()
                            .text(
                                    "window.status.probe-rejected",
                                    "Could not start connection test right now. Please try again.")));
        }
    }

    /** Retries a single failed sync event by id. */
    void retrySyncEvent(final long eventId) {
        final PluginContext active = currentContext();
        if (active == null || !enabled) {
            return;
        }
        final Optional<BackupArtifactHandle> retained = syncHistory.retryHandle(eventId);
        if (retained.isPresent()) {
            final BackupArtifactHandle handle = retained.get();
            scannedArtifacts.remove(handle.fileName() + ":" + handle.sizeBytes());
            submitUpload(active, List.of(handle));
            return;
        }
        // Temporary save-triggered artifacts were already discarded: re-run the current auto-backup artifact list.
        final List<BackupArtifactHandle> current = currentArtifactHandles();
        if (!current.isEmpty()) {
            for (BackupArtifactHandle handle : current) {
                scannedArtifacts.remove(handle.fileName() + ":" + handle.sizeBytes());
            }
            submitUpload(active, current);
        }
    }

    /** Retries all failed sync events (non-temporary retained handles, or current auto-backup list). */
    void retryFailedEvents() {
        final PluginContext active = currentContext();
        if (active == null || !enabled) {
            return;
        }
        final List<WebDavSyncEvent> failed = syncHistory.failedEvents();
        if (failed.isEmpty()) {
            return;
        }
        final List<BackupArtifactHandle> handles = new ArrayList<>();
        final Set<String> seenKeys = new java.util.HashSet<>();
        boolean needsCurrentAutoBackupList = false;
        for (WebDavSyncEvent event : failed) {
            final Optional<BackupArtifactHandle> retained = syncHistory.retryHandle(event.id());
            if (retained.isPresent()) {
                final BackupArtifactHandle handle = retained.get();
                final String key = handle.fileName() + ":" + handle.sizeBytes();
                if (seenKeys.add(key)) {
                    scannedArtifacts.remove(key);
                    handles.add(handle);
                }
            } else {
                needsCurrentAutoBackupList = true;
            }
        }
        if (needsCurrentAutoBackupList) {
            for (BackupArtifactHandle handle : currentArtifactHandles()) {
                final String key = handle.fileName() + ":" + handle.sizeBytes();
                if (seenKeys.add(key)) {
                    scannedArtifacts.remove(key);
                    handles.add(handle);
                }
            }
        }
        if (!handles.isEmpty()) {
            submitUpload(active, handles);
        }
    }

    WebDavSyncHistory syncHistory() {
        return syncHistory;
    }

    WebDavBackupWindow backupWindowForTests() {
        synchronized (windowLock) {
            return backupWindow;
        }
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

    /** Observes completed backups and triggers uploads in AUTO_BACKUP_SYNC mode. */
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
        final PluginContext current = currentContext();
        if (current == null) {
            return List.of();
        }
        try {
            return current.services().require(EditorAutoBackupService.class).artifacts();
        } catch (RuntimeException unavailable) {
            current.logger()
                    .warn("WEBDAV_ARTIFACTS_UNAVAILABLE reason="
                            + unavailable.getClass().getSimpleName());
            return List.of();
        }
    }

    /**
     * Hands the upload to the long-task lane: the save completion callback runs on the
     * plugin's completion lane, whose 5s bound would interrupt ordinary WebDAV transfers.
     */
    private void submitUpload(final PluginContext active, final List<BackupArtifactHandle> artifacts) {
        final List<BackupArtifactHandle> pending = List.copyOf(artifacts);
        final TaskSubmission submission = active.tasks()
                .submit(new PluginTaskRequest(
                        new TaskId("webdav-upload-" + uploadSequence.incrementAndGet()),
                        PluginTaskKind.LONG_RUNNING,
                        PluginTaskPriority.NORMAL,
                        token -> syncCompletedArtifacts(pending)));
        if (!submission.accepted()) {
            active.logger()
                    .warn("WEBDAV_SYNC_REJECTED reason="
                            + submission.rejectionReason().map(Enum::name).orElse("UNKNOWN"));
            final String rejectedReason = active.localization()
                    .text(
                            "error.upload-rejected",
                            "Upload could not be scheduled right now. Open WebDAV Backup to retry.");
            for (BackupArtifactHandle artifact : pending) {
                syncHistory.recordFailure(artifact.fileName(), artifact.sizeBytes(), rejectedReason, artifact);
            }
            if (!pending.isEmpty()) {
                notifyFailureStatus(active, pending.get(0).fileName());
            }
            cleanupTempArtifacts(pending);
        }
    }

    private void syncCompletedArtifacts(final List<BackupArtifactHandle> artifacts) {
        final PluginContext ctx = requireContext();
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
        if (active == null) {
            ctx.logger().info("WEBDAV_SYNC_SKIPPED reason=target-unavailable");
            final String unavailableReason = ctx.localization()
                    .text(
                            "error.target-unavailable",
                            "WebDAV configuration is not ready. Open WebDAV Backup to check settings.");
            for (BackupArtifactHandle artifact : artifacts) {
                syncHistory.recordFailure(artifact.fileName(), artifact.sizeBytes(), unavailableReason, artifact);
            }
            if (!artifacts.isEmpty()) {
                notifyFailureStatus(ctx, artifacts.get(0).fileName());
            }
            cleanupTempArtifacts(artifacts);
            return;
        }
        final boolean syncEnabled = lastSavedConfig == null || lastSavedConfig.enabled();
        try {
            final int uploadedCount = uploadBatch(ctx, active, artifacts, syncEnabled);
            if (uploadedCount > 0) {
                ctx.logger().info("WEBDAV_SYNC_COMPLETED files=" + uploadedCount);
            }
        } finally {
            cleanupTempArtifacts(artifacts);
        }
    }

    /**
     * Uploads a batch of artifacts concurrently up to {@link #MAX_CONCURRENT_UPLOADS}
     * on the dedicated dispatch pool, waiting for every submitted upload to finish
     * before returning so callers can safely clean up temporary artifacts afterward.
     */
    private int uploadBatch(
            final PluginContext ctx,
            final WebDavSyncTarget active,
            final List<BackupArtifactHandle> artifacts,
            final boolean syncEnabled) {
        if (artifacts.isEmpty()) {
            return 0;
        }
        final java.util.concurrent.ExecutorService dispatcher = batchUploadWorkers();
        if (dispatcher == null) {
            for (BackupArtifactHandle artifact : artifacts) {
                scannedArtifacts.remove(artifact.fileName() + ":" + artifact.sizeBytes());
            }
            return 0;
        }
        record SubmittedUpload(BackupArtifactHandle artifact, java.util.concurrent.Future<Boolean> future) {}
        final List<SubmittedUpload> submitted = new ArrayList<>(artifacts.size());
        for (int index = 0; index < artifacts.size(); index++) {
            final BackupArtifactHandle artifact = artifacts.get(index);
            try {
                final java.util.concurrent.Future<Boolean> future =
                        dispatcher.submit(() -> uploadSingleArtifact(ctx, active, artifact, syncEnabled));
                submitted.add(new SubmittedUpload(artifact, future));
            } catch (java.util.concurrent.RejectedExecutionException stopped) {
                for (int remaining = index; remaining < artifacts.size(); remaining++) {
                    final BackupArtifactHandle unsubmitted = artifacts.get(remaining);
                    scannedArtifacts.remove(unsubmitted.fileName() + ":" + unsubmitted.sizeBytes());
                }
                break;
            }
        }
        int uploadedCount = 0;
        boolean interrupted = false;
        for (SubmittedUpload entry : submitted) {
            if (interrupted) {
                entry.future().cancel(true);
                scannedArtifacts.remove(
                        entry.artifact().fileName() + ":" + entry.artifact().sizeBytes());
                continue;
            }
            try {
                if (Boolean.TRUE.equals(entry.future().get())) {
                    uploadedCount++;
                }
            } catch (InterruptedException caught) {
                interrupted = true;
                Thread.currentThread().interrupt();
                entry.future().cancel(true);
                scannedArtifacts.remove(
                        entry.artifact().fileName() + ":" + entry.artifact().sizeBytes());
            } catch (java.util.concurrent.CancellationException cancelled) {
                scannedArtifacts.remove(
                        entry.artifact().fileName() + ":" + entry.artifact().sizeBytes());
            } catch (java.util.concurrent.ExecutionException failure) {
                final Throwable cause = failure.getCause();
                if (cause instanceof ThreadDeath || cause instanceof VirtualMachineError) {
                    throw (Error) cause;
                }
                scannedArtifacts.remove(
                        entry.artifact().fileName() + ":" + entry.artifact().sizeBytes());
            }
        }
        return uploadedCount;
    }

    private boolean uploadSingleArtifact(
            final PluginContext ctx,
            final WebDavSyncTarget active,
            final BackupArtifactHandle artifact,
            final boolean syncEnabled) {
        ctx.logger().info("WEBDAV_SYNC_UPLOAD file=" + artifact.fileName());
        try {
            active.sync(List.of(artifact));
            if (syncEnabled) {
                syncHistory.recordSuccess(artifact.fileName(), artifact.sizeBytes());
            }
            return true;
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (RuntimeException | Error failure) {
            ctx.logger().warn("WEBDAV_SYNC_FAILED " + failure.getClass().getSimpleName());
            scannedArtifacts.remove(artifact.fileName() + ":" + artifact.sizeBytes());
            final String friendlyReason = WebDavErrorMapper.toUserMessage(ctx.localization(), failure);
            syncHistory.recordFailure(artifact.fileName(), artifact.sizeBytes(), friendlyReason, artifact);
            notifyFailureStatus(ctx, artifact.fileName());
            return false;
        }
    }

    private void cleanupTempArtifacts(final List<BackupArtifactHandle> artifacts) {
        for (BackupArtifactHandle artifact : artifacts) {
            if (artifact.temporary()) {
                pendingTempArtifacts.remove(artifact);
                discardTempArtifact(artifact);
            }
        }
    }

    private void cleanupPendingTempArtifacts() {
        for (BackupArtifactHandle artifact : List.copyOf(pendingTempArtifacts)) {
            pendingTempArtifacts.remove(artifact);
            discardTempArtifact(artifact);
        }
    }

    /**
     * Discards one runtime-created temporary artifact through the handle: the
     * runtime performs the confined delete (and prunes the empty temp
     * directory), so the plugin never touches the filesystem.
     */
    private void discardTempArtifact(final BackupArtifactHandle artifact) {
        final PluginContext active = currentContext();
        try {
            artifact.discard();
            if (active != null) {
                active.logger().info("WEBDAV_TEMP_CLEANUP file=" + artifact.fileName());
            }
        } catch (IOException | RuntimeException failure) {
            if (active != null) {
                active.logger().warn("WEBDAV_TEMP_CLEANUP_FAILED file=" + artifact.fileName());
            }
        }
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
            stopScanner();
        }
    }

    private static boolean sameUploadDestination(final WebDavConfig first, final WebDavConfig second) {
        return java.util.Objects.equals(first.url(), second.url())
                && java.util.Objects.equals(first.remotePath(), second.remotePath())
                && java.util.Objects.equals(first.username(), second.username());
    }

    // Preserve active watch and dedup state when refreshTarget repeats for the same upload destination.
    private void startScanner(final boolean resetDedup) {
        final Path backupDir = resolveHostBackupDir();
        synchronized (watchLock) {
            if (!resetDedup
                    && backupWatchThread != null
                    && backupWatchThread.isAlive()
                    && java.util.Objects.equals(watchedBackupDir, backupDir)) {
                return;
            }
        }
        stopScanner();
        if (resetDedup) {
            scannedArtifacts.clear();
        }
        // Subscribe to directory events BEFORE running the single startup reconciliation pass
        // so artifacts written concurrently during startup are never missed.
        if (backupDir != null) {
            startDirectoryWatcher(backupDir);
        }
        submitAutoBackupScan();
    }

    private void submitAutoBackupScan() {
        final java.util.concurrent.ScheduledExecutorService sched;
        synchronized (workersLock) {
            sched = workersShutdown ? null : scheduler;
        }
        if (sched == null) {
            return;
        }
        try {
            sched.execute(this::scanPeriod);
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // Plugin is shutting down; ignore late event-triggered scan.
        }
    }

    private Path resolveHostBackupDir() {
        final PluginContext ctx = currentContext();
        if (ctx == null) {
            return null;
        }
        try {
            final EditorAutoBackupService service =
                    ctx.services().find(EditorAutoBackupService.class).orElse(null);
            if (service == null || !service.isAvailable()) {
                return null;
            }
            final java.util.Optional<String> display = service.settings().backupDirDisplay();
            if (display.isEmpty() || display.get().isBlank()) {
                return null;
            }
            return Path.of(display.get());
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private void startDirectoryWatcher(final Path backupDir) {
        final Path targetBackupDir = backupDir.toAbsolutePath().normalize();
        final ActiveWatch initialWatch = registerNearestWatchDirectory(targetBackupDir, null);
        if (initialWatch == null) {
            return;
        }
        final Thread watcher = new Thread(
                () -> watchBackupDirectory(targetBackupDir, initialWatch.registration(), initialWatch.watchedDir()),
                "turboism-webdav-autobackup-watch-" + workerSequence.incrementAndGet());
        watcher.setDaemon(true);
        synchronized (watchLock) {
            backupWatchService = initialWatch.registration().watchService();
            backupWatchThread = watcher;
            watchedBackupDir = backupDir;
        }
        watcher.start();
    }

    record WatchRegistration(java.nio.file.WatchService watchService, java.nio.file.WatchKey watchKey) {}

    private record ActiveWatch(Path watchedDir, WatchRegistration registration) {}

    private ActiveWatch registerNearestWatchDirectory(final Path targetBackupDir, final Path stopAtDir) {
        Path candidate = targetBackupDir;
        while (candidate != null && !candidate.equals(stopAtDir)) {
            java.nio.file.WatchService watchService = null;
            try {
                watchService = candidate.getFileSystem().newWatchService();
                final java.nio.file.WatchKey watchKey = candidate.register(
                        watchService,
                        java.nio.file.StandardWatchEventKinds.ENTRY_CREATE,
                        java.nio.file.StandardWatchEventKinds.ENTRY_MODIFY,
                        java.nio.file.StandardWatchEventKinds.OVERFLOW);
                return new ActiveWatch(candidate, new WatchRegistration(watchService, watchKey));
            } catch (java.nio.file.NoSuchFileException | java.nio.file.NotDirectoryException missing) {
                closeWatchServiceQuietly(watchService);
                candidate = candidate.getParent();
            } catch (IOException | RuntimeException failure) {
                closeWatchServiceQuietly(watchService);
                final PluginContext active = currentContext();
                if (active != null) {
                    active.logger()
                            .warn("WEBDAV_AUTO_WATCH_FAILED "
                                    + failure.getClass().getSimpleName());
                }
                return null;
            }
        }
        if (stopAtDir == null) {
            final PluginContext active = currentContext();
            if (active != null) {
                active.logger().warn("WEBDAV_AUTO_WATCH_FAILED NoExistingAncestor");
            }
        }
        return null;
    }

    WatchRegistration registerWatchDirectory(final Path directory) {
        java.nio.file.WatchService watchService = null;
        try {
            watchService = directory.getFileSystem().newWatchService();
            final java.nio.file.WatchKey watchKey = directory.register(
                    watchService,
                    java.nio.file.StandardWatchEventKinds.ENTRY_CREATE,
                    java.nio.file.StandardWatchEventKinds.ENTRY_MODIFY,
                    java.nio.file.StandardWatchEventKinds.OVERFLOW);
            return new WatchRegistration(watchService, watchKey);
        } catch (IOException | RuntimeException failure) {
            closeWatchServiceQuietly(watchService);
            final PluginContext active = currentContext();
            if (active != null) {
                active.logger()
                        .warn("WEBDAV_AUTO_WATCH_FAILED " + failure.getClass().getSimpleName());
            }
            return null;
        }
    }

    private static void closeWatchServiceQuietly(final java.nio.file.WatchService watchService) {
        if (watchService == null) {
            return;
        }
        try {
            watchService.close();
        } catch (IOException ignored) {
            // Already closed or closing.
        }
    }

    private void watchBackupDirectory(
            final Path targetBackupDir, final WatchRegistration initialRegistration, final Path initialWatchDir) {
        java.nio.file.WatchService currentService = initialRegistration.watchService();
        java.nio.file.WatchKey currentKey = initialRegistration.watchKey();
        Path currentWatchDir = initialWatchDir;
        try {
            while (!Thread.currentThread().isInterrupted()) {
                if (!currentWatchDir.equals(targetBackupDir)) {
                    final ActiveWatch promotedWatch = registerNearestWatchDirectory(targetBackupDir, currentWatchDir);
                    if (promotedWatch != null) {
                        final WatchRegistration promoted = promotedWatch.registration();
                        final boolean activeWatcher;
                        synchronized (watchLock) {
                            activeWatcher = backupWatchThread == Thread.currentThread();
                            if (activeWatcher) {
                                backupWatchService = promoted.watchService();
                            }
                        }
                        if (!activeWatcher) {
                            promoted.watchKey().cancel();
                            closeWatchServiceQuietly(promoted.watchService());
                            return;
                        }
                        currentKey.cancel();
                        closeWatchServiceQuietly(currentService);
                        currentService = promoted.watchService();
                        currentKey = promoted.watchKey();
                        currentWatchDir = promotedWatch.watchedDir();
                        if (currentWatchDir.equals(targetBackupDir)
                                && triggerMode == WebDavConfig.RemoteTrigger.AUTO_BACKUP_SYNC) {
                            submitAutoBackupScan();
                        }
                        continue;
                    }
                }
                final java.nio.file.WatchKey key;
                try {
                    key = currentService.take();
                } catch (InterruptedException | java.nio.file.ClosedWatchServiceException stopped) {
                    return;
                }
                boolean relevant = false;
                final boolean watchingTarget = currentWatchDir.equals(targetBackupDir);
                for (java.nio.file.WatchEvent<?> event : key.pollEvents()) {
                    final java.nio.file.WatchEvent.Kind<?> kind = event.kind();
                    if (kind == java.nio.file.StandardWatchEventKinds.OVERFLOW) {
                        relevant = true;
                        continue;
                    }
                    if (!watchingTarget) {
                        continue;
                    }
                    final Object context = event.context();
                    if (context instanceof Path relative) {
                        final String name = relative.getFileName().toString();
                        if (name.contains("_backup") && name.endsWith(".cmo3")) {
                            relevant = true;
                        }
                    }
                }
                final boolean valid = key.reset();
                if (watchingTarget && relevant && triggerMode == WebDavConfig.RemoteTrigger.AUTO_BACKUP_SYNC) {
                    submitAutoBackupScan();
                }
                if (!valid) {
                    return;
                }
            }
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (RuntimeException | Error failure) {
            final PluginContext active = currentContext();
            if (active != null) {
                active.logger()
                        .warn("WEBDAV_AUTO_WATCH_FAILED " + failure.getClass().getSimpleName());
            }
        } finally {
            currentKey.cancel();
            closeWatchServiceQuietly(currentService);
        }
    }

    private void stopScanner() {
        final java.nio.file.WatchService service;
        final Thread thread;
        synchronized (watchLock) {
            service = backupWatchService;
            thread = backupWatchThread;
            backupWatchService = null;
            backupWatchThread = null;
            watchedBackupDir = null;
        }
        if (service != null) {
            try {
                service.close();
            } catch (IOException ignored) {
                // Best-effort close on teardown.
            }
        }
        if (thread != null) {
            thread.interrupt();
        }
    }

    /** One scanner period; runs on the plugin's scheduled worker thread. */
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
        uploadBatch(ctx, active, fresh, syncEnabled);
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
}
