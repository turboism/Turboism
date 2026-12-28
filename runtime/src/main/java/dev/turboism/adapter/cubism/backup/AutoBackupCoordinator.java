package dev.turboism.adapter.cubism.backup;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.backup.BackupArtifactHandle;
import dev.turboism.sdk.cubism.backup.BackupCompletedEvent;
import dev.turboism.sdk.cubism.backup.BackupDocumentStatus;
import dev.turboism.sdk.cubism.backup.BackupLifecycleEvent;
import dev.turboism.sdk.cubism.backup.BackupRunResult;
import dev.turboism.sdk.cubism.backup.BackupSyncTarget;
import dev.turboism.sdk.cubism.backup.EditorAutoBackupService;
import dev.turboism.sdk.cubism.backup.EditorAutoBackupSettings;
import dev.turboism.sdk.cubism.backup.EditorAutoBackupStatus;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.task.PluginCompletionFuture;
import dev.turboism.task.RuntimePluginTaskScheduler;
import java.io.File;
import java.io.IOException;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Runtime {@link EditorAutoBackupService}: orchestrates the verified host
 * auto-backup operations, publishes a detached {@link BackupCompletedEvent}, and invokes
 * registered {@link BackupSyncTarget}s with the command-owned artifacts.
 *
 * <p>Guarantees:</p>
 * <ul>
 *   <li>Settings updates snapshot the observed originals, apply the target
 *       through the verified manager setters, read the values back, and on any
 *       failure roll back to the originals with a verified readback. An
 *       unverified rollback fails closed ({@link IllegalStateException}).</li>
 *   <li>{@code backupNow()} registers a {@link WatchService} on the backup
 *       directory before running the host mutation on the host UI thread and
 *       awaits filesystem events (never polling sleeps) until fresh artifacts
 *       appear and document timestamps advance, or the timeout expires; a
 *       timeout completes the stage exceptionally (fail closed).</li>
 *   <li>{@code backupAfterSave()} matches the saved snapshot against the pack
 *       file contents, invokes the verified saveDocument primitive (dirty
 *       condition bypassed), awaits the exact artifact via {@link WatchService}
 *       when not already materialized, and then publishes and syncs like
 *       {@code backupNow()}; per-document saves within the 2-second debounce
 *       window coalesce, and the single host thread serializes every run so
 *       host saveDocument calls never execute concurrently.</li>
 *   <li>Sync-target failures are isolated: a throwing target never corrupts
 *       the backup result or the published event.</li>
 * </ul>
 */
public final class AutoBackupCoordinator implements EditorAutoBackupService, AutoCloseable {

    /** Default backup-completion watch timeout (host produces on a background thread). */
    public static final long DEFAULT_POLL_TIMEOUT_MILLIS = 60_000L;

    /**
     * Bounded {@link WatchService#poll(long, TimeUnit)} wait slice used only after at least one
     * fresh backup artifact has already been observed via filesystem events, so an in-memory
     * {@code lastAutoBackupTime} update that lands right after the file write completes (without
     * emitting another filesystem event) is observed promptly instead of blocking for the full
     * watch timeout.
     */
    private static final long STATUS_SETTLE_WAIT_MILLIS = 25L;

    /** Backup artifact name pattern: {@code <name>_backup<yyyy_MMdd_HHmm>.cmo3}. */
    static final String BACKUP_FILE_MARKER = "_backup";

    /** Per-document save-triggered backup debounce window: saves within this window coalesce. */
    static final long SAVE_DEBOUNCE_WINDOW_MILLIS = 2_000L;

    /** Lifecycle trigger identity of an explicit {@code backupNow} pass. */
    static final String TRIGGER_BACKUP_NOW = "backupNow";

    /** Lifecycle trigger identity of a save-triggered backup pass. */
    static final String TRIGGER_AFTER_SAVE = "backupAfterSave";

    /** Name of the single serial lane every host auto-backup mutation runs on. */
    static final String BACKUP_HOST_THREAD_NAME = "turboism-autobackup-host";

    private final AutoBackupAdapter adapter;
    private final Consumer<BackupCompletedEvent> eventSink;
    private final Consumer<dev.turboism.sdk.event.TurboismEvent> lifecycleSink;
    private final RuntimeEventBroker eventBroker;
    private final PermissionChecker permissions;
    private final Clock clock;
    private final long pollTimeoutMillis;
    private final WatchServiceFactory watchServiceFactory;
    private static final long CLOSE_TIMEOUT_SECONDS = 5L;

    private final Consumer<String> diagnostics;
    private final CopyOnWriteArrayList<BackupSyncTarget> syncTargets = new CopyOnWriteArrayList<>();
    private final ExecutorService hostThread;
    private final RuntimePluginTaskScheduler pluginTasks;
    private final Object lifecycleLock = new Object();
    private final Set<Operation> operations = new HashSet<>();
    private boolean active = true;

    private final ConcurrentHashMap<String, Pending> pendingSaves = new ConcurrentHashMap<>();

    /**
     * Creates a new {@code AutoBackupCoordinator} instance.
     *
     * @param adapter the adapter
     * @param eventBroker the event broker
     * @param clock the clock
     * @param pollTimeoutMillis the poll timeout millis
     */
    public AutoBackupCoordinator(
            final AutoBackupAdapter adapter,
            final RuntimeEventBroker eventBroker,
            final Clock clock,
            final long pollTimeoutMillis) {
        this(adapter, eventBroker, clock, pollTimeoutMillis, reason -> {});
    }

    /**
     * Creates a new {@code AutoBackupCoordinator} instance.
     *
     * @param adapter the adapter
     * @param eventBroker the event broker
     * @param clock the clock
     * @param pollTimeoutMillis the poll timeout millis
     * @param diagnostics the diagnostics
     */
    public AutoBackupCoordinator(
            final AutoBackupAdapter adapter,
            final RuntimeEventBroker eventBroker,
            final Clock clock,
            final long pollTimeoutMillis,
            final Consumer<String> diagnostics) {
        this(
                adapter,
                Objects.requireNonNull(eventBroker, "eventBroker")::publishRuntime,
                clock,
                pollTimeoutMillis,
                diagnostics,
                null,
                PermissionChecker.allowAll(),
                RuntimeThreads.serialLane(RuntimeThreads.daemonThreadsWithFixedName(BACKUP_HOST_THREAD_NAME)),
                lifecycleSinkFor(eventBroker),
                AutoBackupCoordinator::defaultWatchService,
                eventBroker);
    }

    /**
     * Creates a new {@code AutoBackupCoordinator} instance.
     *
     * @param adapter the adapter
     * @param eventBroker the event broker
     * @param clock the clock
     * @param pollTimeoutMillis the poll timeout millis
     * @param diagnostics the diagnostics
     * @param pluginTasks the plugin tasks
     * @param permissions the permissions
     */
    public AutoBackupCoordinator(
            final AutoBackupAdapter adapter,
            final RuntimeEventBroker eventBroker,
            final Clock clock,
            final long pollTimeoutMillis,
            final Consumer<String> diagnostics,
            final RuntimePluginTaskScheduler pluginTasks,
            final PermissionChecker permissions) {
        this(
                adapter,
                Objects.requireNonNull(eventBroker, "eventBroker")::publishRuntime,
                clock,
                pollTimeoutMillis,
                diagnostics,
                pluginTasks,
                permissions,
                RuntimeThreads.serialLane(RuntimeThreads.daemonThreadsWithFixedName(BACKUP_HOST_THREAD_NAME)),
                lifecycleSinkFor(eventBroker),
                AutoBackupCoordinator::defaultWatchService,
                eventBroker);
    }

    private static Consumer<dev.turboism.sdk.event.TurboismEvent> lifecycleSinkFor(
            final RuntimeEventBroker eventBroker) {
        final RuntimeEventBroker broker = Objects.requireNonNull(eventBroker, "eventBroker");
        return event -> {
            if (event instanceof BackupLifecycleEvent.Before) {
                broker.publishRuntimeSync(event);
            } else {
                broker.publishRuntime(event);
            }
        };
    }

    AutoBackupCoordinator(
            final AutoBackupAdapter adapter,
            final Consumer<BackupCompletedEvent> eventSink,
            final Clock clock,
            final long pollTimeoutMillis) {
        this(adapter, eventSink, clock, pollTimeoutMillis, reason -> {}, null);
    }

    AutoBackupCoordinator(
            final AutoBackupAdapter adapter,
            final Consumer<BackupCompletedEvent> eventSink,
            final Clock clock,
            final long pollTimeoutMillis,
            final Consumer<String> diagnostics) {
        this(adapter, eventSink, clock, pollTimeoutMillis, diagnostics, null);
    }

    AutoBackupCoordinator(
            final AutoBackupAdapter adapter,
            final Consumer<BackupCompletedEvent> eventSink,
            final Clock clock,
            final long pollTimeoutMillis,
            final Consumer<String> diagnostics,
            final RuntimePluginTaskScheduler pluginTasks) {
        this(adapter, eventSink, clock, pollTimeoutMillis, diagnostics, pluginTasks, PermissionChecker.allowAll());
    }

    AutoBackupCoordinator(
            final AutoBackupAdapter adapter,
            final Consumer<BackupCompletedEvent> eventSink,
            final Clock clock,
            final long pollTimeoutMillis,
            final Consumer<String> diagnostics,
            final RuntimePluginTaskScheduler pluginTasks,
            final PermissionChecker permissions) {
        this(
                adapter,
                eventSink,
                clock,
                pollTimeoutMillis,
                diagnostics,
                pluginTasks,
                permissions,
                RuntimeThreads.serialLane(RuntimeThreads.daemonThreadsWithFixedName(BACKUP_HOST_THREAD_NAME)));
    }

    AutoBackupCoordinator(
            final AutoBackupAdapter adapter,
            final Consumer<BackupCompletedEvent> eventSink,
            final Clock clock,
            final long pollTimeoutMillis,
            final Consumer<String> diagnostics,
            final RuntimePluginTaskScheduler pluginTasks,
            final ExecutorService hostThread) {
        this(
                adapter,
                eventSink,
                clock,
                pollTimeoutMillis,
                diagnostics,
                pluginTasks,
                PermissionChecker.allowAll(),
                hostThread);
    }

    AutoBackupCoordinator(
            final AutoBackupAdapter adapter,
            final Consumer<BackupCompletedEvent> eventSink,
            final Clock clock,
            final long pollTimeoutMillis,
            final Consumer<String> diagnostics,
            final RuntimePluginTaskScheduler pluginTasks,
            final PermissionChecker permissions,
            final ExecutorService hostThread) {
        this(adapter, eventSink, clock, pollTimeoutMillis, diagnostics, pluginTasks, permissions, hostThread, null);
    }

    AutoBackupCoordinator(
            final AutoBackupAdapter adapter,
            final Consumer<BackupCompletedEvent> eventSink,
            final Clock clock,
            final long pollTimeoutMillis,
            final Consumer<String> diagnostics,
            final RuntimePluginTaskScheduler pluginTasks,
            final PermissionChecker permissions,
            final ExecutorService hostThread,
            final Consumer<dev.turboism.sdk.event.TurboismEvent> lifecycleSink) {
        this(
                adapter,
                eventSink,
                clock,
                pollTimeoutMillis,
                diagnostics,
                pluginTasks,
                permissions,
                hostThread,
                lifecycleSink,
                AutoBackupCoordinator::defaultWatchService);
    }

    AutoBackupCoordinator(
            final AutoBackupAdapter adapter,
            final Consumer<BackupCompletedEvent> eventSink,
            final Clock clock,
            final long pollTimeoutMillis,
            final Consumer<String> diagnostics,
            final RuntimePluginTaskScheduler pluginTasks,
            final PermissionChecker permissions,
            final ExecutorService hostThread,
            final Consumer<dev.turboism.sdk.event.TurboismEvent> lifecycleSink,
            final WatchServiceFactory watchServiceFactory) {
        this(
                adapter,
                eventSink,
                clock,
                pollTimeoutMillis,
                diagnostics,
                pluginTasks,
                permissions,
                hostThread,
                lifecycleSink,
                watchServiceFactory,
                null);
    }

    private AutoBackupCoordinator(
            final AutoBackupAdapter adapter,
            final Consumer<BackupCompletedEvent> eventSink,
            final Clock clock,
            final long pollTimeoutMillis,
            final Consumer<String> diagnostics,
            final RuntimePluginTaskScheduler pluginTasks,
            final PermissionChecker permissions,
            final ExecutorService hostThread,
            final Consumer<dev.turboism.sdk.event.TurboismEvent> lifecycleSink,
            final WatchServiceFactory watchServiceFactory,
            final RuntimeEventBroker eventBroker) {
        this.adapter = Objects.requireNonNull(adapter, "adapter");
        this.eventSink = Objects.requireNonNull(eventSink, "eventSink");
        this.lifecycleSink = lifecycleSink;
        this.eventBroker = eventBroker;
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.clock = Objects.requireNonNull(clock, "clock");
        if (pollTimeoutMillis <= 0) {
            throw new IllegalArgumentException("pollTimeoutMillis must be positive");
        }
        this.pollTimeoutMillis = pollTimeoutMillis;
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.pluginTasks = pluginTasks;
        this.hostThread = Objects.requireNonNull(hostThread, "hostThread");
        this.watchServiceFactory = Objects.requireNonNull(watchServiceFactory, "watchServiceFactory");
    }

    /** Factory for creating and registering a {@link WatchService} on a directory; overridable in tests. */
    @FunctionalInterface
    interface WatchServiceFactory {
        WatchService openAndRegister(Path directory) throws IOException;
    }

    private static WatchService defaultWatchService(final Path directory) throws IOException {
        final WatchService watchService = directory.getFileSystem().newWatchService();
        try {
            directory.register(
                    watchService,
                    StandardWatchEventKinds.ENTRY_CREATE,
                    StandardWatchEventKinds.ENTRY_MODIFY,
                    StandardWatchEventKinds.OVERFLOW);
            return watchService;
        } catch (IOException | RuntimeException failure) {
            closeWatchService(watchService);
            throw failure;
        }
    }

    @Override
    public EditorAutoBackupSettings settings() {
        requireOpen();
        return toSettings(adapter.settings());
    }

    @Override
    public EditorAutoBackupSettings updateSettings(final EditorAutoBackupSettings settings) {
        Objects.requireNonNull(settings, "settings");
        requireOpen();
        final AutoBackupAdapter.Snapshot target =
                new AutoBackupAdapter.Snapshot(settings.enabled(), settings.intervalMinutes(), settings.maxMB(), null);
        final AutoBackupAdapter.Snapshot original = adapter.settings();
        if (matches(original, target)) {
            // No-op short-circuit: identical values produce no setter side effects.
            return toSettings(original);
        }
        try {
            return toSettings(adapter.applySettings(target));
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback failure merged with fatal prioritized before rethrow
            Throwable toThrow = failure;
            try {
                rollbackTo(original);
            } catch (RuntimeException | Error rollbackFailure) {
                // @containment-exempt: rollback failure merged, prioritizing fatal error
                toThrow = FatalErrors.mergeForCleanup(toThrow, rollbackFailure);
            }
            throw FatalErrors.propagate(toThrow);
        }
    }

    @Override
    public boolean isAvailable() {
        final boolean isActive;
        synchronized (lifecycleLock) {
            isActive = active;
        }
        if (!isActive) {
            return false;
        }
        // The adapter probe runs outside lifecycleLock: an outermost
        // DynamicRuntimeHostAdapters call may run host-session teardown on
        // this thread, and that callback must never execute while the
        // lifecycle lock is held. A throwing probe is an unavailable host,
        // never an escaping failure — isAvailable is a total contract.
        try {
            return adapter.available();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    @Override
    public List<EditorAutoBackupStatus> statuses() {
        requireOpen();
        return adapter.documents().stream().map(AutoBackupCoordinator::toStatus).toList();
    }

    @Override
    public List<BackupArtifactHandle> artifacts() {
        permissions.check(PermissionIds.TURBOISM_CUBISM_BACKUP_OBSERVE, "cubism.backup.artifacts");
        requireOpen();
        final File backupDir = adapter.settings().backupDir();
        if (backupDir == null) {
            return List.of();
        }
        final Path directory = backupDir.toPath();
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            return List.of();
        }
        try (var stream = Files.list(directory)) {
            return stream.filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                    .sorted(Comparator.comparing(path -> path.getFileName().toString()))
                    .map(path -> RuntimeBackupArtifactHandle.issue(path, directory, false, permissions))
                    .collect(java.util.stream.Collectors.toUnmodifiableList());
        } catch (IOException failure) {
            throw new IllegalStateException("auto-backup artifact listing failed", failure);
        }
    }

    @Override
    public CompletionStage<BackupRunResult> backupNow() {
        return submit("backupNow", this::runBackupNow);
    }

    @Override
    public CompletionStage<BackupRunResult> backupAfterSave(final ProjectContentSnapshot saved) {
        Objects.requireNonNull(saved, "saved");
        final String key = saveKey(saved);
        final long now = clock.millis();
        synchronized (lifecycleLock) {
            requireOpenLocked();
            // Lazy expiry keeps the debounce map bounded to one entry per live document.
            pendingSaves
                    .entrySet()
                    .removeIf(entry -> now - entry.getValue().scheduledAtMillis >= SAVE_DEBOUNCE_WINDOW_MILLIS);
            final Pending existing = pendingSaves.get(key);
            if (existing != null && now - existing.scheduledAtMillis < SAVE_DEBOUNCE_WINDOW_MILLIS) {
                // Idempotent debounce: a save within the per-document window is
                // coalesced into the in-flight backup and observes its outcome.
                return existing.operation.stage();
            }
            final Operation operation = operation("backupAfterSave", () -> runBackupAfterSave(saved));
            final Pending pending = new Pending(now, operation);
            pendingSaves.put(key, pending);
            if (!executeLocked(operation)) {
                pendingSaves.remove(key, pending);
            }
            return operation.stage();
        }
    }

    private CompletionStage<BackupRunResult> submit(
            final String operationName, final java.util.function.Supplier<BackupRunResult> action) {
        synchronized (lifecycleLock) {
            requireOpenLocked();
            return submitLocked(operationName, action).stage();
        }
    }

    private Operation submitLocked(
            final String operationName, final java.util.function.Supplier<BackupRunResult> action) {
        final Operation operation = operation(operationName, action);
        executeLocked(operation);
        return operation;
    }

    private Operation operation(final String operationName, final java.util.function.Supplier<BackupRunResult> action) {
        return new Operation(operationName, action, completion());
    }

    private boolean executeLocked(final Operation operation) {
        operations.add(operation);
        try {
            hostThread.execute(operation);
            return true;
        } catch (RejectedExecutionException exception) {
            operations.remove(operation);
            operation.cancel();
            return false;
        }
    }

    private PluginCompletionFuture<BackupRunResult> completion() {
        if (pluginTasks == null) {
            return new PluginCompletionFuture<>(Runnable::run);
        }
        return new PluginCompletionFuture<>(pluginTasks::dispatchContinuation, this::acceptsContinuations);
    }

    @Override
    public Registration registerSyncTarget(final BackupSyncTarget target) {
        Objects.requireNonNull(target, "target");
        requireOpen();
        syncTargets.add(target);
        return () -> syncTargets.remove(target);
    }

    @Override
    public void close() {
        final List<Operation> toCancel;
        synchronized (lifecycleLock) {
            if (active) {
                active = false;
                toCancel = List.copyOf(operations);
                pendingSaves.clear();
            } else {
                toCancel = List.of();
            }
        }
        toCancel.forEach(Operation::cancel);
        // Repeat the interrupt and bounded wait on every close attempt. A previous
        // lifecycle pass may have timed out; a retained-generation reaper must be
        // able to retry quiescence rather than treating active=false as success.
        hostThread.shutdownNow();
        try {
            if (!hostThread.awaitTermination(CLOSE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Auto-backup host operations did not quiesce before scope close");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(
                    "Interrupted while waiting for auto-backup host operation quiescence", exception);
        }
        if (pluginTasks != null) {
            pluginTasks.awaitContinuationQuiescence(java.time.Duration.ofSeconds(CLOSE_TIMEOUT_SECONDS));
        }
    }

    private java.util.Optional<String> checkBackupVeto(final String trigger) {
        if (eventBroker == null) {
            return java.util.Optional.empty();
        }
        return eventBroker.publishRuntimeCancellableScoped(BackupLifecycleEvent.BeforeVeto.class, () -> {
            final BackupLifecycleEvent.BeforeVeto.Callback callback =
                    BackupLifecycleEvent.BeforeVeto.openCallback(trigger);
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public BackupLifecycleEvent.BeforeVeto event() {
                    return callback.event();
                }

                @Override
                public void close() {
                    callback.close();
                }
            };
        });
    }

    private BackupRunResult runBackupNow() {
        final long startedAt = clock.millis();
        final java.util.Optional<String> veto = checkBackupVeto(TRIGGER_BACKUP_NOW);
        if (veto.isPresent()) {
            diagnostics.accept("backupNow:vetoed " + veto.get());
            return new BackupRunResult(clock.millis(), List.of(), List.of());
        }
        publishLifecycle(new BackupLifecycleEvent.Before(TRIGGER_BACKUP_NOW));
        final List<BackupArtifactHandle> handles;
        final BackupRunResult result;
        final BackupCompletedEvent completion;
        try {
            final AutoBackupAdapter.Snapshot before = adapter.settings();
            final List<AutoBackupAdapter.Document> beforeDocuments = adapter.documents();
            final Path backupDir =
                    before.backupDir() == null ? null : before.backupDir().toPath();
            final WatchService watchService = registerDirectoryWatch(backupDir);
            final List<File> newFiles;
            try {
                adapter.triggerBackupNow();
                newFiles = awaitBackupNowArtifacts(watchService, backupDir, beforeDocuments, startedAt);
            } finally {
                closeWatchService(watchService);
            }
            final Path artifactRoot = backupDir;
            handles = newFiles.stream()
                    .map(file -> handle(file, artifactRoot, false))
                    .toList();
            final List<EditorAutoBackupStatus> statuses = adapter.documents().stream()
                    .map(AutoBackupCoordinator::toStatus)
                    .toList();
            result = new BackupRunResult(clock.millis(), handles, statuses);
            completion = observation(result);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            publishLifecycle(new BackupLifecycleEvent.Failed(
                    TRIGGER_BACKUP_NOW, Math.max(0L, clock.millis()), formatFailureSummary(failure)));
            throw failure;
        }

        // The detached observation is published first; then internal sync targets run.
        // A throwing target is isolated and can never corrupt the command result.
        publishLifecycle(new BackupLifecycleEvent.On(completion.artifacts()));
        publishLifecycle(new BackupLifecycleEvent.After(completion));
        eventSink.accept(completion);
        for (BackupSyncTarget target : syncTargets) {
            try {
                target.sync(handles);
            } catch (RuntimeException | Error targetFailure) {
                FatalErrors.rethrowIfFatal(targetFailure);
                diagnostics.accept("backupNow:sync-target-failed "
                        + targetFailure.getClass().getName());
            }
        }
        return result;
    }

    private BackupRunResult runBackupAfterSave(final ProjectContentSnapshot saved) {
        final long startedAt = clock.millis();
        final java.util.Optional<String> veto = checkBackupVeto(TRIGGER_AFTER_SAVE);
        if (veto.isPresent()) {
            diagnostics.accept("backupAfterSave:vetoed " + veto.get());
            return new BackupRunResult(clock.millis(), List.of(), List.of());
        }
        publishLifecycle(new BackupLifecycleEvent.Before(TRIGGER_AFTER_SAVE));
        final BackupArtifactHandle handle;
        final BackupRunResult result;
        final BackupCompletedEvent completion;
        try {
            final AutoBackupAdapter.Snapshot before = adapter.settings();
            if (before.backupDir() == null) {
                throw new IllegalStateException("auto-backup backup directory is unavailable");
            }
            final File matchFile = saved.filePath().map(Path::toFile).orElseGet(() -> new File(saved.name()));
            final File artifact = adapter.saveDocumentFor(matchFile, saved.documentIds(), startedAt);
            if (artifact == null) {
                // No pack file content matches the saved snapshot: fail closed with a
                // self-diagnosing message (attempted identity + available pack contents).
                final String packNames = adapter.documents().stream()
                        .map(AutoBackupAdapter.Document::name)
                        .collect(java.util.stream.Collectors.joining(", "));
                final String matchName = matchFile.getName().isEmpty() ? saved.name() : matchFile.getName();
                throw new IllegalStateException(
                        "auto-backup save-triggered backup: no pack content matches the saved document: "
                                + saved.name()
                                + "; attempted match file: " + matchName
                                + "; pack contents: " + packNames);
            }
            final File confirmed = awaitArtifact(artifact, startedAt);
            // Save-triggered artifacts are runtime-owned temp copies; the handle
            // confines them to their temp directory and permits discard.
            handle = handle(confirmed, confirmed.toPath().getParent(), true);
            final List<EditorAutoBackupStatus> statuses = adapter.documents().stream()
                    .map(AutoBackupCoordinator::toStatus)
                    .toList();
            result = new BackupRunResult(clock.millis(), List.of(handle), statuses);
            completion = observation(result);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            publishLifecycle(new BackupLifecycleEvent.Failed(
                    TRIGGER_AFTER_SAVE, Math.max(0L, clock.millis()), formatFailureSummary(failure)));
            throw failure;
        }
        publishLifecycle(new BackupLifecycleEvent.On(completion.artifacts()));
        publishLifecycle(new BackupLifecycleEvent.After(completion));
        eventSink.accept(completion);
        for (BackupSyncTarget target : syncTargets) {
            try {
                target.sync(List.of(handle));
            } catch (RuntimeException | Error targetFailure) {
                FatalErrors.rethrowIfFatal(targetFailure);
                diagnostics.accept("backupAfterSave:sync-target-failed "
                        + targetFailure.getClass().getName());
            }
        }
        return result;
    }

    /**
     * Issues an opaque handle over {@code file} confined to {@code root} — the
     * host backup directory for scanned artifacts, the {@code turboism-backup-*}
     * temp directory for save-triggered ones. A null root falls back to the
     * file's parent so a handle can never claim a wider scope. {@code temporary}
     * is asserted by the caller: save-triggered artifacts are runtime-owned temp
     * copies, scanned host-directory artifacts are never temporary.
     */
    private BackupArtifactHandle handle(final File file, final Path root, final boolean temporary) {
        final Path path = file.toPath();
        final Path issuingRoot = root == null ? path.getParent() : root;
        return RuntimeBackupArtifactHandle.issue(path, issuingRoot, temporary, permissions);
    }

    private static BackupCompletedEvent observation(final BackupRunResult result) {
        return new BackupCompletedEvent(
                result.completedAtMillis(),
                result.artifacts().stream().map(BackupArtifactHandle::artifact).toList(),
                result.statuses().stream()
                        .map(status -> new BackupDocumentStatus(
                                status.documentName(),
                                status.lastAutoBackupTimeMillis(),
                                status.lastSavedTimeMillis(),
                                status.modifiedAfterSaving()))
                        .toList());
    }

    /** Awaits the exact save-triggered artifact (size &gt; 0) via {@link WatchService} until ready or timeout. */
    private File awaitArtifact(final File artifact, final long startedAt) {
        if (isArtifactReady(artifact)) {
            return artifact;
        }
        final Path artifactPath = artifact.toPath().toAbsolutePath();
        final Path parentDir = artifactPath.getParent();
        final Path targetName = artifactPath.getFileName();
        if (parentDir == null || targetName == null || !Files.isDirectory(parentDir)) {
            throw new IllegalStateException("auto-backup save-triggered artifact timeout after " + pollTimeoutMillis
                    + " ms: " + artifact.getName());
        }
        final WatchService watchService = registerDirectoryWatch(parentDir);
        if (watchService == null) {
            if (isArtifactReady(artifact)) {
                return artifact;
            }
            throw new IllegalStateException("auto-backup save-triggered artifact timeout after " + pollTimeoutMillis
                    + " ms: " + artifact.getName());
        }
        final long deadlineMillis = startedAt + pollTimeoutMillis;
        final long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(pollTimeoutMillis);
        try {
            if (isArtifactReady(artifact)) {
                return artifact;
            }
            while (true) {
                final long remainingMillis = remainingTimeoutMillis(deadlineMillis, deadlineNanos);
                if (remainingMillis <= 0L) {
                    if (isArtifactReady(artifact)) {
                        return artifact;
                    }
                    throw new IllegalStateException("auto-backup save-triggered artifact timeout after "
                            + pollTimeoutMillis + " ms: " + artifact.getName());
                }
                final WatchKey key;
                try {
                    key = watchService.poll(remainingMillis, TimeUnit.MILLISECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("auto-backup watch interrupted", interrupted);
                } catch (ClosedWatchServiceException closed) {
                    throw new IllegalStateException("auto-backup watch closed", closed);
                }
                if (key == null) {
                    if (isArtifactReady(artifact)) {
                        return artifact;
                    }
                    continue;
                }
                for (final WatchEvent<?> event : key.pollEvents()) {
                    final WatchEvent.Kind<?> kind = event.kind();
                    if (kind == StandardWatchEventKinds.OVERFLOW) {
                        if (isArtifactReady(artifact)) {
                            return artifact;
                        }
                        continue;
                    }
                    if (kind == StandardWatchEventKinds.ENTRY_CREATE || kind == StandardWatchEventKinds.ENTRY_MODIFY) {
                        final Object context = event.context();
                        if (context instanceof Path relative
                                && targetName.equals(relative)
                                && isArtifactReady(artifact)) {
                            return artifact;
                        }
                    }
                }
                if (!key.reset()) {
                    if (isArtifactReady(artifact)) {
                        return artifact;
                    }
                    throw new IllegalStateException("auto-backup save-triggered artifact timeout after "
                            + pollTimeoutMillis + " ms: " + artifact.getName());
                }
            }
        } finally {
            closeWatchService(watchService);
        }
    }

    private static boolean isArtifactReady(final File artifact) {
        return artifact.isFile() && artifact.length() > 0L;
    }

    private static String saveKey(final ProjectContentSnapshot saved) {
        return saved.kind().name().toLowerCase(java.util.Locale.ROOT) + ":" + saved.name();
    }

    /**
     * Awaits {@link WatchService} notifications on the backup directory until at least one fresh
     * {@code <name>_backup*.cmo3} artifact (size &gt; 0) appears and document
     * {@code lastAutoBackupTime} advances, or the timeout expires. Falls back to a single
     * directory scan only on {@link StandardWatchEventKinds#OVERFLOW}.
     */
    private List<File> awaitBackupNowArtifacts(
            final WatchService watchService,
            final Path backupDir,
            final List<AutoBackupAdapter.Document> beforeDocuments,
            final long startedAt) {
        if (watchService == null || backupDir == null) {
            throw new IllegalStateException("auto-backup completion timeout after " + pollTimeoutMillis + " ms");
        }
        final Map<String, File> discovered = new TreeMap<>();
        final long deadlineMillis = startedAt + pollTimeoutMillis;
        final long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(pollTimeoutMillis);
        while (true) {
            final long remainingMillis = remainingTimeoutMillis(deadlineMillis, deadlineNanos);
            if (remainingMillis <= 0L) {
                if (!discovered.isEmpty() && lastAutoBackupAdvanced(beforeDocuments)) {
                    return List.copyOf(discovered.values());
                }
                throw new IllegalStateException("auto-backup completion timeout after " + pollTimeoutMillis + " ms");
            }
            final long pollWaitMillis =
                    discovered.isEmpty() ? remainingMillis : Math.min(remainingMillis, STATUS_SETTLE_WAIT_MILLIS);
            final WatchKey key;
            try {
                key = watchService.poll(pollWaitMillis, TimeUnit.MILLISECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("auto-backup watch interrupted", interrupted);
            } catch (ClosedWatchServiceException closed) {
                throw new IllegalStateException("auto-backup watch closed", closed);
            }
            if (key == null) {
                if (!discovered.isEmpty() && lastAutoBackupAdvanced(beforeDocuments)) {
                    return List.copyOf(discovered.values());
                }
                continue;
            }
            boolean overflowed = false;
            for (final WatchEvent<?> event : key.pollEvents()) {
                final WatchEvent.Kind<?> kind = event.kind();
                if (kind == StandardWatchEventKinds.OVERFLOW) {
                    overflowed = true;
                    continue;
                }
                if (kind == StandardWatchEventKinds.ENTRY_CREATE || kind == StandardWatchEventKinds.ENTRY_MODIFY) {
                    final Object context = event.context();
                    if (context instanceof Path relative) {
                        final Path candidate = backupDir.resolve(relative);
                        if (isFreshBackupArtifact(candidate, startedAt)) {
                            discovered.put(candidate.getFileName().toString(), candidate.toFile());
                        }
                    }
                }
            }
            if (overflowed) {
                for (final File file : scanForFreshArtifacts(backupDir, startedAt)) {
                    discovered.put(file.getName(), file);
                }
            }
            final boolean valid = key.reset();
            if (!discovered.isEmpty() && lastAutoBackupAdvanced(beforeDocuments)) {
                return List.copyOf(discovered.values());
            }
            if (!valid) {
                throw new IllegalStateException("auto-backup completion timeout after " + pollTimeoutMillis + " ms");
            }
        }
    }

    private long remainingTimeoutMillis(final long deadlineMillis, final long deadlineNanos) {
        final long clockRemaining = deadlineMillis - clock.millis();
        final long nanoRemaining = TimeUnit.NANOSECONDS.toMillis(deadlineNanos - System.nanoTime());
        return Math.min(clockRemaining, nanoRemaining);
    }

    private WatchService registerDirectoryWatch(final Path directory) {
        if (directory == null || !Files.isDirectory(directory)) {
            return null;
        }
        try {
            return watchServiceFactory.openAndRegister(directory);
        } catch (IOException failure) {
            throw new IllegalStateException("auto-backup directory watch registration failed", failure);
        }
    }

    private static void closeWatchService(final WatchService watchService) {
        if (watchService == null) {
            return;
        }
        try {
            watchService.close();
        } catch (IOException ignored) {
            // Best-effort cleanup in finally.
        }
    }

    private static boolean isFreshBackupArtifact(final Path path, final long startedAt) {
        if (!Files.isRegularFile(path)) {
            return false;
        }
        final Path fileNamePath = path.getFileName();
        if (fileNamePath == null) {
            return false;
        }
        final String fileName = fileNamePath.toString();
        if (!fileName.contains(BACKUP_FILE_MARKER) || !fileName.endsWith(".cmo3")) {
            return false;
        }
        try {
            return Files.size(path) > 0L && Files.getLastModifiedTime(path).toMillis() >= startedAt - 1000L;
        } catch (IOException failure) {
            return false;
        }
    }

    private List<File> scanForFreshArtifacts(final Path backupDir, final long startedAt) {
        if (backupDir == null || !Files.isDirectory(backupDir)) {
            return List.of();
        }
        final List<File> fresh = new ArrayList<>();
        try (var stream = Files.list(backupDir)) {
            stream.filter(path -> isFreshBackupArtifact(path, startedAt))
                    .sorted(Comparator.comparing(path -> path.getFileName().toString()))
                    .forEach(path -> fresh.add(path.toFile()));
        } catch (IOException unavailable) {
            return List.of();
        }
        return List.copyOf(fresh);
    }

    /** In-flight save-triggered backup pending per document (debounce + coalescing). */
    private record Pending(long scheduledAtMillis, Operation operation) {}

    private boolean lastAutoBackupAdvanced(final List<AutoBackupAdapter.Document> before) {
        final List<AutoBackupAdapter.Document> now = adapter.documents();
        for (AutoBackupAdapter.Document beforeDocument : before) {
            for (AutoBackupAdapter.Document afterDocument : now) {
                if (Objects.equals(beforeDocument.file(), afterDocument.file())) {
                    if (afterDocument.lastAutoBackupTimeMillis() > beforeDocument.lastAutoBackupTimeMillis()) {
                        return true;
                    }
                    break;
                }
            }
        }
        return false;
    }

    private void rollbackTo(final AutoBackupAdapter.Snapshot original) {
        // Restore the exact observed originals and verify by readback. When the host
        // cannot restore them, applySettings throws and the caller fails closed.
        final AutoBackupAdapter.Snapshot readback = adapter.applySettings(original);
        if (!matches(original, readback)) {
            throw new IllegalStateException("auto-backup rollback unverified: readback mismatch");
        }
    }

    private static boolean matches(final AutoBackupAdapter.Snapshot expected, final AutoBackupAdapter.Snapshot actual) {
        return expected.enabled() == actual.enabled()
                && expected.intervalMinutes() == actual.intervalMinutes()
                && expected.maxMB() == actual.maxMB();
    }

    private static EditorAutoBackupSettings toSettings(final AutoBackupAdapter.Snapshot snapshot) {
        return new EditorAutoBackupSettings(
                snapshot.enabled(),
                snapshot.intervalMinutes(),
                snapshot.maxMB(),
                java.util.Optional.ofNullable(snapshot.backupDir()).map(File::getPath));
    }

    private static EditorAutoBackupStatus toStatus(final AutoBackupAdapter.Document document) {
        return new EditorAutoBackupStatus(
                document.name(),
                document.lastAutoBackupTimeMillis(),
                document.lastSavedTimeMillis(),
                document.modifiedAfterSaving());
    }

    private void requireOpen() {
        synchronized (lifecycleLock) {
            requireOpenLocked();
        }
    }

    private void requireOpenLocked() {
        if (!active) {
            throw new IllegalStateException("auto-backup coordinator is closed");
        }
    }

    private boolean acceptsContinuations() {
        synchronized (lifecycleLock) {
            return active;
        }
    }

    private void remove(final Operation operation) {
        synchronized (lifecycleLock) {
            operations.remove(operation);
        }
    }

    private final class Operation implements Runnable {
        private final String name;
        private final java.util.function.Supplier<BackupRunResult> action;
        private final PluginCompletionFuture<BackupRunResult> completion;
        private final AtomicBoolean started = new AtomicBoolean(false);
        private final AtomicBoolean settled = new AtomicBoolean(false);

        private Operation(
                final String name,
                final java.util.function.Supplier<BackupRunResult> action,
                final PluginCompletionFuture<BackupRunResult> completion) {
            this.name = Objects.requireNonNull(name, "name");
            this.action = Objects.requireNonNull(action, "action");
            this.completion = Objects.requireNonNull(completion, "completion");
        }

        private CompletionStage<BackupRunResult> stage() {
            return completion.stage();
        }

        @Override
        public void run() {
            if (!started.compareAndSet(false, true) || settled.get()) {
                finish();
                return;
            }
            try {
                if (Thread.currentThread().isInterrupted()) {
                    cancel();
                } else {
                    settle(action.get());
                }
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                diagnose(name + ":failed " + failure.getClass().getName());
                settleExceptionally(sanitize(failure));
            } finally {
                finish();
            }
        }

        private void cancel() {
            settleExceptionally(
                    new IllegalStateException("auto-backup operation is unavailable during plugin scope close"));
            if (!started.get()) {
                finish();
            }
        }

        private void settle(final BackupRunResult result) {
            if (settled.compareAndSet(false, true)) {
                completion.settle(result);
            }
        }

        private void settleExceptionally(final Throwable failure) {
            if (settled.compareAndSet(false, true)) {
                completion.settleExceptionally(failure);
            }
        }

        private void finish() {
            remove(this);
        }
    }

    /** Publishes one backup lifecycle state; a failing sink never changes the command result. */
    private void publishLifecycle(final BackupLifecycleEvent event) {
        final Consumer<dev.turboism.sdk.event.TurboismEvent> sink = lifecycleSink;
        if (sink == null) {
            return;
        }
        try {
            sink.accept(event);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            diagnose("backup-lifecycle-event-failed " + failure.getClass().getName());
        }
    }

    private void diagnose(final String message) {
        try {
            diagnostics.accept(message);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            // Diagnostics cannot keep a plugin-facing completion stage unsettled.
        }
    }

    private static final int MAX_FAILURE_SUMMARY_LENGTH = 240;
    private static final int MAX_RAW_FAILURE_MESSAGE_LENGTH = 2_048;
    private static final String REDACTED_PATH_PLACEHOLDER = "<path>";
    private static final String DEFAULT_FAILURE_SUMMARY = "backup failed";
    private static final String FAILURE_SUMMARY_ELLIPSIS = "...";
    private static final int FAILURE_SUMMARY_TRUNCATED_PREFIX_LENGTH =
            MAX_FAILURE_SUMMARY_LENGTH - FAILURE_SUMMARY_ELLIPSIS.length();
    private static final java.util.regex.Pattern HOST_PATH_PATTERN = java.util.regex.Pattern.compile(
            "(?:file://|[A-Za-z]:[\\\\/]|\\\\\\\\|(?<![A-Za-z0-9._-])/)(?:[^\\s;,\"']+(?:\\s+[^\\s;,\"']*[\\\\/][^\\s;,\"']*)*)");
    private static final java.util.regex.Pattern RELATIVE_PATH_PATTERN =
            java.util.regex.Pattern.compile("[^\\s;,\"'()\\[\\]{}:\\\\/]+[\\\\/][^\\s;,\"'()\\[\\]{}]*");
    private static final java.util.regex.Pattern CONTROL_OR_WHITESPACE_PATTERN =
            java.util.regex.Pattern.compile("[\\p{Cntrl}\\s]+");

    private static String formatFailureSummary(final Throwable failure) {
        final String raw = failure == null ? null : failure.getMessage();
        String candidate = raw == null ? "" : raw;
        if (candidate.length() > MAX_RAW_FAILURE_MESSAGE_LENGTH) {
            candidate = candidate.substring(0, MAX_RAW_FAILURE_MESSAGE_LENGTH);
        }
        candidate = HOST_PATH_PATTERN.matcher(candidate).replaceAll(REDACTED_PATH_PLACEHOLDER);
        candidate = RELATIVE_PATH_PATTERN.matcher(candidate).replaceAll(REDACTED_PATH_PLACEHOLDER);
        candidate =
                CONTROL_OR_WHITESPACE_PATTERN.matcher(candidate).replaceAll(" ").trim();
        if (candidate.isEmpty()) {
            final String typeName = failure == null ? "" : failure.getClass().getSimpleName();
            candidate = typeName.isEmpty() ? DEFAULT_FAILURE_SUMMARY : typeName;
        }
        if (candidate.length() > MAX_FAILURE_SUMMARY_LENGTH) {
            return candidate.substring(0, FAILURE_SUMMARY_TRUNCATED_PREFIX_LENGTH) + FAILURE_SUMMARY_ELLIPSIS;
        }
        return candidate;
    }

    private static Throwable sanitize(final Throwable failure) {
        return failure instanceof RuntimeException || failure instanceof Error
                ? failure
                : new IllegalStateException("auto-backup run failed safely", failure);
    }
}
