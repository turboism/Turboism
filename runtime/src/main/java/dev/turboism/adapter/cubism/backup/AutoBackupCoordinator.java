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
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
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
 *   <li>{@code backupNow()} runs the host mutation on the host UI thread and
 *       polls (never fixed sleeps) the backup directory and the document
 *       timestamps until artifacts appear or the timeout expires; a timeout
 *       completes the stage exceptionally (fail closed).</li>
 *   <li>{@code backupAfterSave()} matches the saved snapshot against the pack
 *       file contents, invokes the verified saveDocument primitive (dirty
 *       condition bypassed), polls the exact artifact, and then publishes and
 *       syncs like {@code backupNow()}; per-document saves within the 2-second
 *       debounce window coalesce, and the single host thread serializes every
 *       run so host saveDocument calls never execute concurrently.</li>
 *   <li>Sync-target failures are isolated: a throwing target never corrupts
 *       the backup result or the published event.</li>
 * </ul>
 */
public final class AutoBackupCoordinator implements EditorAutoBackupService, AutoCloseable {

    /** Default backup-completion polling timeout (host produces on a background thread). */
    public static final long DEFAULT_POLL_TIMEOUT_MILLIS = 60_000L;

    static final long POLL_INTERVAL_MILLIS = 500L;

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
    private final PermissionChecker permissions;
    private final Clock clock;
    private final long pollTimeoutMillis;
    private final long pollIntervalMillis;
    private static final long CLOSE_TIMEOUT_SECONDS = 5L;

    private final Consumer<String> diagnostics;
    private final CopyOnWriteArrayList<BackupSyncTarget> syncTargets = new CopyOnWriteArrayList<>();
    private final ExecutorService hostThread;
    private final RuntimePluginTaskScheduler pluginTasks;
    private final Object lifecycleLock = new Object();
    private final Set<Operation> operations = new HashSet<>();
    private boolean active = true;

    private final ConcurrentHashMap<String, Pending> pendingSaves = new ConcurrentHashMap<>();

    public AutoBackupCoordinator(
            final AutoBackupAdapter adapter,
            final RuntimeEventBroker eventBroker,
            final Clock clock,
            final long pollTimeoutMillis) {
        this(adapter, eventBroker, clock, pollTimeoutMillis, reason -> {});
    }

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
                Objects.requireNonNull(eventBroker, "eventBroker")::publishRuntime);
    }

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
                Objects.requireNonNull(eventBroker, "eventBroker")::publishRuntime);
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
        this.adapter = Objects.requireNonNull(adapter, "adapter");
        this.eventSink = Objects.requireNonNull(eventSink, "eventSink");
        this.lifecycleSink = lifecycleSink;
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.clock = Objects.requireNonNull(clock, "clock");
        if (pollTimeoutMillis <= 0) {
            throw new IllegalArgumentException("pollTimeoutMillis must be positive");
        }
        this.pollTimeoutMillis = pollTimeoutMillis;
        this.pollIntervalMillis = Math.min(POLL_INTERVAL_MILLIS, pollTimeoutMillis);
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.pluginTasks = pluginTasks;
        this.hostThread = Objects.requireNonNull(hostThread, "hostThread");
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

    private BackupRunResult runBackupNow() {
        final long startedAt = clock.millis();
        publishLifecycle(new BackupLifecycleEvent.Before(TRIGGER_BACKUP_NOW));
        final AutoBackupAdapter.Snapshot before = adapter.settings();
        final List<AutoBackupAdapter.Document> beforeDocuments = adapter.documents();
        adapter.triggerBackupNow();

        final List<File> newFiles = pollForArtifacts(before, beforeDocuments, startedAt);
        final Path artifactRoot =
                before.backupDir() == null ? null : before.backupDir().toPath();
        final List<BackupArtifactHandle> handles =
                newFiles.stream().map(file -> handle(file, artifactRoot, false)).toList();
        final List<EditorAutoBackupStatus> statuses = adapter.documents().stream()
                .map(AutoBackupCoordinator::toStatus)
                .toList();
        final BackupRunResult result = new BackupRunResult(clock.millis(), handles, statuses);

        // The detached observation is published first; then internal sync targets run.
        // A throwing target is isolated and can never corrupt the command result.
        final BackupCompletedEvent completion = observation(result);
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
        publishLifecycle(new BackupLifecycleEvent.Before(TRIGGER_AFTER_SAVE));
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
            throw new IllegalStateException(
                    "auto-backup save-triggered backup: no pack content matches the saved document: "
                            + saved.name()
                            + "; attempted match file: " + matchFile.getPath()
                            + "; pack contents: " + packNames);
        }
        final File confirmed = pollForArtifact(artifact, startedAt);
        // Save-triggered artifacts are runtime-owned temp copies; the handle
        // confines them to their temp directory and permits discard.
        final BackupArtifactHandle handle = handle(confirmed, confirmed.toPath().getParent(), true);
        final List<EditorAutoBackupStatus> statuses = adapter.documents().stream()
                .map(AutoBackupCoordinator::toStatus)
                .toList();
        final BackupRunResult result = new BackupRunResult(clock.millis(), List.of(handle), statuses);
        final BackupCompletedEvent completion = observation(result);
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

    /** Polls the exact save-triggered artifact (size &gt; 0) until it appears or the timeout expires. */
    private File pollForArtifact(final File artifact, final long startedAt) {
        final long deadline = startedAt + pollTimeoutMillis;
        while (true) {
            if (artifact.isFile() && artifact.length() > 0) {
                return artifact;
            }
            if (clock.millis() >= deadline) {
                throw new IllegalStateException("auto-backup save-triggered artifact timeout after " + pollTimeoutMillis
                        + " ms: " + artifact.getName());
            }
            try {
                Thread.sleep(pollIntervalMillis);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("auto-backup polling interrupted", interrupted);
            }
        }
    }

    private static String saveKey(final ProjectContentSnapshot saved) {
        return saved.kind().name().toLowerCase(java.util.Locale.ROOT) + ":" + saved.name();
    }

    /**
     * Polls the backup directory and the document lastAutoBackupTime values until
     * a fresh {@code <name>_backup*.cmo3} artifact (size &gt; 0) appears, or the
     * timeout expires. Polling only; never a fixed sleep to guess completion.
     */
    private List<File> pollForArtifacts(
            final AutoBackupAdapter.Snapshot before,
            final List<AutoBackupAdapter.Document> beforeDocuments,
            final long startedAt) {
        final Path backupDir =
                before.backupDir() == null ? null : before.backupDir().toPath();
        final long deadline = startedAt + pollTimeoutMillis;
        while (true) {
            final List<File> fresh = scanForFreshArtifacts(backupDir, startedAt);
            if (!fresh.isEmpty() && lastAutoBackupAdvanced(beforeDocuments)) {
                return fresh;
            }
            if (clock.millis() >= deadline) {
                throw new IllegalStateException("auto-backup completion timeout after " + pollTimeoutMillis + " ms");
            }
            try {
                Thread.sleep(pollIntervalMillis);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("auto-backup polling interrupted", interrupted);
            }
        }
    }

    private List<File> scanForFreshArtifacts(final Path backupDir, final long startedAt) {
        if (backupDir == null || !Files.isDirectory(backupDir)) {
            return List.of();
        }
        final List<File> fresh = new ArrayList<>();
        try (var stream = Files.list(backupDir)) {
            stream.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().contains(BACKUP_FILE_MARKER))
                    .filter(path -> path.getFileName().toString().endsWith(".cmo3"))
                    .filter(path -> {
                        try {
                            return Files.size(path) > 0
                                    && Files.getLastModifiedTime(path).toMillis() >= startedAt - 1000L;
                        } catch (IOException failure) {
                            return false;
                        }
                    })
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

    private static Throwable sanitize(final Throwable failure) {
        return failure instanceof RuntimeException || failure instanceof Error
                ? failure
                : new IllegalStateException("auto-backup run failed safely", failure);
    }

    private static ThreadFactory daemon(final String name) {
        return RuntimeThreads.daemonThreadsWithFixedName(name);
    }
}
