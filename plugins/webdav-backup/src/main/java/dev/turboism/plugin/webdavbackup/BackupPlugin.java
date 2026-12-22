package dev.turboism.plugin.webdavbackup;

import dev.turboism.plugin.webdavbackup.application.ConfigBindingResult;
import dev.turboism.plugin.webdavbackup.application.WebDavConfigSchema;
import dev.turboism.plugin.webdavbackup.application.WebDavErrorMessages;
import dev.turboism.plugin.webdavbackup.application.WebDavSettingsBinding;
import dev.turboism.plugin.webdavbackup.application.WebDavSettingsContribution;
import dev.turboism.plugin.webdavbackup.webdav.WebDavConfig;
import dev.turboism.plugin.webdavbackup.webdav.WebDavSyncTarget;
import dev.turboism.sdk.action.ActionRegistry;
import dev.turboism.sdk.config.PluginConfigChangedEvent;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.backup.BackupArtifactHandle;
import dev.turboism.sdk.cubism.backup.BackupCompletedEvent;
import dev.turboism.sdk.cubism.backup.BackupLifecycleEvent;
import dev.turboism.sdk.cubism.backup.EditorAutoBackupService;
import dev.turboism.sdk.cubism.hook.AnimationFileHooks;
import dev.turboism.sdk.cubism.hook.ModelFileHooks;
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
import dev.turboism.sdk.ui.settings.SettingsActionHandle;
import dev.turboism.sdk.ui.settings.SettingsActionProgress;
import dev.turboism.sdk.ui.settings.SettingsActionResult;
import dev.turboism.sdk.ui.settings.SettingsContribution;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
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
public final class BackupPlugin extends AbstractTurboismPlugin implements ModelFileHooks, AnimationFileHooks {

    static final String TEST_CONNECTION_ACTION_ID = "backup.webdav.test-connection";
    static final String CONNECTION_DIALOG_ID = "backup.webdav.test-connection.result";
    static final String STATUS_BACKUP_FAILED_ID = "webdav-backup.save-backup-failed";
    static final String STATUS_UPLOAD_FAILED_ID = "webdav-backup.upload-failed";
    static final String STATUS_VERIFY_REJECTED_ID = "webdav-backup.verify-rejected";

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
    private volatile WebDavSyncTarget target;
    private volatile boolean enabled;
    private volatile WebDavConfig lastSavedConfig;
    private volatile WebDavConfig.RemoteTrigger triggerMode = WebDavConfig.RemoteTrigger.SAVE_TRIGGERED;
    private final Set<BackupArtifactHandle> pendingTempArtifacts = ConcurrentHashMap.newKeySet();
    private final Set<String> scannedArtifacts = ConcurrentHashMap.newKeySet();
    private final AtomicLong uploadSequence = new AtomicLong();

    /**
     * Plugin-scoped worker lifecycle: every reader, retry and scanner thread
     * the plugin ever spawns lives on one of these two executors, created in
     * {@link #enable()} and shut down (with a bounded wait) in
     * {@link #disable()}. No thread survives a plugin disable, so a reload can
     * never leave the old plugin classloader pinned behind live workers.
     */
    private final Object workersLock = new Object();

    /** Delays and periods: target retries and the auto-backup scanner. */
    private java.util.concurrent.ScheduledExecutorService scheduler;

    /** Blocking upload work: publisher drains and HTTP client dependent tasks. */
    private java.util.concurrent.ExecutorService uploadWorkers;

    /** Set while the worker executors are stopped; guards late rebuilds. */
    private boolean workersShutdown = true;

    private volatile java.util.concurrent.ScheduledFuture<?> scannerFuture;
    private volatile java.util.concurrent.ScheduledFuture<?> retryFuture;
    private final AtomicLong workerSequence = new AtomicLong();

    /** Bound on draining the plugin worker executors during disable(). */
    static final long WORKER_SHUTDOWN_BOUND_MILLIS = 5_000L;

    @Override
    public void init(final PluginContext context) {
        super.init(context);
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
        try (DisposableScope cleanup = new DisposableScope()) {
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

    @Override
    public void onModelSaved(final ProjectContentSnapshot model) {
        backupAfterSave(model);
    }

    @Override
    public void onAnimationSaved(final ProjectContentSnapshot animation) {
        backupAfterSave(animation);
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
            targetRetryAttempts = 0;
            target = buildTarget(config);
            if (target == null) {
                return; // the plugin workers are stopped — nothing can upload
            }
            lastSavedConfig = config;
            logger.info("WEBDAV_TARGET_READY url=" + sanitizedUrl(config)
                    + " remotePath=" + config.remotePath()
                    + " enabled=" + config.enabled());
            syncTriggerMode(config);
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
                    if (reason.startsWith("webdav:put-ok")) {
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
        }
    }

    /**
     * Interrupts and joins the plugin worker executors within a bounded wait.
     * In-flight publisher drains exit as soon as their current chunk finishes
     * because the interrupted {@code client.send} cancels the subscription.
     */
    private void shutdownWorkers() {
        final java.util.concurrent.ScheduledExecutorService sched;
        final java.util.concurrent.ExecutorService workers;
        synchronized (workersLock) {
            workersShutdown = true;
            sched = scheduler;
            scheduler = null;
            workers = uploadWorkers;
            uploadWorkers = null;
        }
        shutdownAndAwait(sched);
        shutdownAndAwait(workers);
    }

    private void shutdownAndAwait(final java.util.concurrent.ExecutorService executor) {
        if (executor == null) {
            return;
        }
        executor.shutdownNow();
        try {
            if (!executor.awaitTermination(WORKER_SHUTDOWN_BOUND_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS)) {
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

    /** AUTO_BACKUP_SYNC scan period. */
    static final long AUTO_BACKUP_SCAN_INTERVAL_MILLIS = 30_000L;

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
                            notifyStatus(
                                    callbackContext,
                                    STATUS_BACKUP_FAILED_ID,
                                    "ERROR",
                                    callbackContext
                                            .localization()
                                            .format("status.backup-failed", safeDocumentName(saved)));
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
                notifyStatus(
                        activeContext,
                        STATUS_BACKUP_FAILED_ID,
                        "ERROR",
                        activeContext.localization().format("status.backup-failed", safeDocumentName(saved)));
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
                WebDavSettingsContribution.build(active.localization(), active.config(), this::startConnectionTest)) {
            disposalScope().register(ui.contributeSettings(contribution));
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
                        token -> reportConnectionTest(
                                active, ui, probeConnection(active).message())));
        if (!submission.accepted()) {
            active.logger()
                    .warn("WEBDAV_VERIFY_REJECTED reason="
                            + submission.rejectionReason().map(Enum::name).orElse("UNKNOWN"));
            notifyStatus(
                    active,
                    STATUS_VERIFY_REJECTED_ID,
                    "WARNING",
                    active.localization().text("status.verify-rejected"));
        }
    }

    /**
     * Starts an asynchronous connection probe for the inline settings action control,
     * running on the long-task lane and reporting progress and plain-language results.
     */
    SettingsActionHandle startConnectionTest() {
        final PluginContext active = currentContext();
        if (active == null) {
            throw new IllegalStateException("WebDAV backup plugin is not active");
        }
        final String title = active.localization().text("settings.test-connection", "Test WebDAV connection");
        final String progressMessage = active.localization().text("settings.test-connection.progress");
        final CompletableFuture<SettingsActionResult> completion = new CompletableFuture<>();
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        final TaskSubmission submission = active.tasks()
                .submit(new PluginTaskRequest(
                        new TaskId("webdav-verify-" + uploadSequence.incrementAndGet()),
                        PluginTaskKind.LONG_RUNNING,
                        PluginTaskPriority.NORMAL,
                        token -> {
                            if (cancelled.get() || token.isCancellationRequested()) {
                                completion.complete(SettingsActionResult.failed(
                                        title, active.localization().text("settings.test-result.cancelled")));
                                return;
                            }
                            final ConnectionProbeResult probe = probeConnection(active);
                            if (cancelled.get() || token.isCancellationRequested()) {
                                completion.complete(SettingsActionResult.failed(
                                        title, active.localization().text("settings.test-result.cancelled")));
                                return;
                            }
                            completion.complete(
                                    probe.connected()
                                            ? SettingsActionResult.succeeded(title, probe.message())
                                            : SettingsActionResult.failed(title, probe.message()));
                        }));
        if (!submission.accepted()) {
            active.logger()
                    .warn("WEBDAV_VERIFY_REJECTED reason="
                            + submission.rejectionReason().map(Enum::name).orElse("UNKNOWN"));
            notifyStatus(
                    active,
                    STATUS_VERIFY_REJECTED_ID,
                    "WARNING",
                    active.localization().text("status.verify-rejected"));
            completion.complete(
                    SettingsActionResult.failed(title, active.localization().text("settings.test-result.rejected")));
        }
        return new SettingsActionHandle() {
            @Override
            public SettingsActionProgress progress() {
                return SettingsActionProgress.indeterminate(progressMessage);
            }

            @Override
            public CompletionStage<SettingsActionResult> completion() {
                return completion;
            }

            @Override
            public boolean cancel() {
                if (!cancelled.compareAndSet(false, true)) {
                    return false;
                }
                if (submission.accepted() && submission.handle() != null) {
                    submission.handle().cancel();
                }
                completion.complete(SettingsActionResult.failed(
                        title, active.localization().text("settings.test-result.cancelled")));
                return true;
            }
        };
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

    /** Runs the endpoint probe and returns the localized outcome. */
    private ConnectionProbeResult probeConnection(final PluginContext active) {
        final WebDavConfig probe;
        try {
            probe = binding.read().toCompletableFuture().join();
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (RuntimeException | Error failure) {
            return new ConnectionProbeResult(false, active.localization().text("settings.test-result.unavailable"));
        }
        if (probe == null) {
            return new ConnectionProbeResult(false, active.localization().text("settings.test-result.unavailable"));
        }
        try (WebDavSyncTarget verifier =
                new WebDavSyncTarget(probe, reason -> active.logger().warn("webdav-verify " + reason))) {
            verifier.verify();
            return new ConnectionProbeResult(true, active.localization().text("settings.test-result.connected"));
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (RuntimeException | Error failure) {
            return new ConnectionProbeResult(false, WebDavErrorMessages.describe(active.localization(), failure));
        }
    }

    private record ConnectionProbeResult(boolean connected, String message) {}

    /** Observes completed backups and records save-triggered remote-backup activity. */
    @SubscribeEvent
    public void onBackupCompleted(final BackupCompletedEvent event) {
        if (triggerMode == WebDavConfig.RemoteTrigger.SAVE_TRIGGERED) {
            requireContext()
                    .logger()
                    .info("BACKUP_COMPLETED artifacts=" + event.artifacts().size());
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
            notifyStatus(
                    active,
                    STATUS_UPLOAD_FAILED_ID,
                    "ERROR",
                    active.localization().text("status.upload-rejected"));
            cleanupTempArtifacts(pending);
        }
    }

    private void syncCompletedArtifacts(final List<BackupArtifactHandle> artifacts) {
        WebDavSyncTarget active = target;
        if (active == null && lastSavedConfig != null) {
            synchronized (this) {
                if (target == null) {
                    target = buildTarget(lastSavedConfig);
                    requireContext()
                            .logger()
                            .info("WEBDAV_TARGET_LAZY_REBUILT url="
                                    + sanitizedUrl(lastSavedConfig)
                                    + " remotePath=" + lastSavedConfig.remotePath()
                                    + " enabled=" + lastSavedConfig.enabled());
                }
                active = target;
            }
        }
        if (active == null) {
            final PluginContext ctx = requireContext();
            ctx.logger().info("WEBDAV_SYNC_SKIPPED reason=target-unavailable");
            notifyStatus(
                    ctx, STATUS_UPLOAD_FAILED_ID, "WARNING", ctx.localization().text("status.upload-unavailable"));
            cleanupTempArtifacts(artifacts);
            return;
        }
        try {
            for (BackupArtifactHandle artifact : artifacts) {
                requireContext().logger().info("WEBDAV_SYNC_UPLOAD file=" + artifact.fileName());
            }
            active.sync(artifacts);
            requireContext().logger().info("WEBDAV_SYNC_COMPLETED files=" + artifacts.size());
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (RuntimeException | Error failure) {
            final PluginContext ctx = requireContext();
            ctx.logger().warn("WEBDAV_SYNC_FAILED " + failure.getClass().getSimpleName());
            notifyStatus(ctx, STATUS_UPLOAD_FAILED_ID, "ERROR", formatUploadFailureStatus(ctx, artifacts, failure));
        } finally {
            cleanupTempArtifacts(artifacts);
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
        try {
            artifact.discard();
            requireContext().logger().info("WEBDAV_TEMP_CLEANUP file=" + artifact.fileName());
        } catch (IOException | RuntimeException failure) {
            requireContext().logger().warn("WEBDAV_TEMP_CLEANUP_FAILED file=" + artifact.fileName());
        }
    }

    /** Applies the trigger mode from the active config and (re)starts/stopping the scanner. */
    private void syncTriggerMode(final WebDavConfig config) {
        triggerMode = config.remoteTrigger();
        requireContext().logger().info("WEBDAV_TRIGGER_MODE mode=" + triggerMode.name());
        if (triggerMode == WebDavConfig.RemoteTrigger.AUTO_BACKUP_SYNC) {
            startScanner();
        } else {
            stopScanner();
        }
    }

    private void startScanner() {
        stopScanner();
        scannedArtifacts.clear();
        final java.util.concurrent.ScheduledExecutorService sched;
        synchronized (workersLock) {
            sched = workersShutdown ? null : scheduler;
        }
        if (sched == null) {
            return;
        }
        try {
            scannerFuture = sched.scheduleWithFixedDelay(
                    this::scanPeriod, 0L, AUTO_BACKUP_SCAN_INTERVAL_MILLIS, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.RejectedExecutionException stopped) {
            scannerFuture = null;
        }
    }

    private void stopScanner() {
        final java.util.concurrent.ScheduledFuture<?> pending = scannerFuture;
        scannerFuture = null;
        if (pending != null) {
            pending.cancel(false);
        }
    }

    /** One scanner period; runs on the plugin's scheduled worker thread. */
    private void scanPeriod() {
        try {
            scanOnce();
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (RuntimeException | Error failure) {
            final PluginContext active = currentContext();
            if (active != null) {
                active.logger()
                        .warn("WEBDAV_AUTO_SCAN_FAILED " + failure.getClass().getSimpleName());
                notifyStatus(
                        active,
                        STATUS_UPLOAD_FAILED_ID,
                        "ERROR",
                        formatUploadFailureStatus(active, List.of(), failure));
            }
        }
    }

    private void notifyStatus(
            final PluginContext active, final String id, final String severity, final String message) {
        if (active == null || message == null || message.isBlank()) {
            return;
        }
        final UiHostCapabilityService ui = uiHost(active);
        if (ui == null) {
            return;
        }
        try {
            ui.notifyStatus(new StatusNotification(id, severity, message));
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (RuntimeException | Error failure) {
            active.logger()
                    .warn("WEBDAV_STATUS_NOTIFY_FAILED " + failure.getClass().getSimpleName());
        }
    }

    private static String formatUploadFailureStatus(
            final PluginContext active, final List<BackupArtifactHandle> artifacts, final Throwable failure) {
        final String reason = WebDavErrorMessages.describe(active.localization(), failure);
        if (artifacts != null && !artifacts.isEmpty()) {
            final String fileName = artifacts.get(0).fileName();
            if (fileName != null && !fileName.isBlank()) {
                return active.localization().format("status.upload-failed", fileName, reason);
            }
        }
        return active.localization().format("status.upload-failed.generic", reason);
    }

    private static String safeDocumentName(final ProjectContentSnapshot saved) {
        final String name = saved == null ? null : saved.name();
        return (name == null || name.isBlank()) ? "model" : name;
    }

    /** Uploads new {@code _backup*.cmo3} host artifacts (dedup by name+size); never deletes them. */
    void scanOnce() {
        final WebDavSyncTarget active = target;
        if (active == null || currentContext() == null) {
            return;
        }
        final List<BackupArtifactHandle> fresh =
                requireContext().services().require(EditorAutoBackupService.class).artifacts().stream()
                        .filter(artifact -> artifact.fileName().contains("_backup"))
                        .filter(artifact -> artifact.fileName().endsWith(".cmo3"))
                        .filter(artifact -> artifact.sizeBytes() > 0
                                && scannedArtifacts.add(artifact.fileName() + ":" + artifact.sizeBytes()))
                        .sorted(java.util.Comparator.comparing(BackupArtifactHandle::fileName))
                        .toList();
        for (BackupArtifactHandle artifact : fresh) {
            requireContext().logger().info("WEBDAV_SYNC_UPLOAD file=" + artifact.fileName());
        }
        if (!fresh.isEmpty()) {
            active.sync(fresh);
        }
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
