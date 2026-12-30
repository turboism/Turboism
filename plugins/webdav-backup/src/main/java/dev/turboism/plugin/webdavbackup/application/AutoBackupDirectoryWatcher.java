package dev.turboism.plugin.webdavbackup.application;

import dev.turboism.sdk.cubism.backup.EditorAutoBackupService;
import dev.turboism.sdk.plugin.PluginContext;
import java.io.IOException;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Watches the host auto-backup directory (or its nearest existing ancestor until created) and
 * triggers scans whenever a {@code _backup*.cmo3} file appears or changes.
 */
public final class AutoBackupDirectoryWatcher {

    /**
     * Pair of a {@link WatchService} and its active {@link WatchKey}.
     *
     * @param watchService active filesystem watch service
     * @param watchKey registered watch key for the directory
     */
    public record WatchRegistration(WatchService watchService, WatchKey watchKey) {}

    private record ActiveWatch(Path watchedDir, WatchRegistration registration) {}

    private final Object watchLock = new Object();
    private WatchService backupWatchService;
    private Thread backupWatchThread;
    private Path watchedBackupDir;

    private final Supplier<PluginContext> contextSupplier;
    private final BooleanSupplier autoBackupSyncActive;
    private final Runnable onBackupDetected;
    private final AtomicLong workerSequence;

    /**
     * Creates a directory watcher for host auto-backup files.
     *
     * @param contextSupplier supplier for the active plugin context
     * @param autoBackupSyncActive supplier returning whether auto-backup sync is enabled
     * @param onBackupDetected callback invoked when a backup file change is detected
     * @param workerSequence sequence counter used to name daemon watcher threads
     */
    public AutoBackupDirectoryWatcher(
            final Supplier<PluginContext> contextSupplier,
            final BooleanSupplier autoBackupSyncActive,
            final Runnable onBackupDetected,
            final AtomicLong workerSequence) {
        this.contextSupplier = Objects.requireNonNull(contextSupplier, "contextSupplier");
        this.autoBackupSyncActive = Objects.requireNonNull(autoBackupSyncActive, "autoBackupSyncActive");
        this.onBackupDetected = Objects.requireNonNull(onBackupDetected, "onBackupDetected");
        this.workerSequence = Objects.requireNonNull(workerSequence, "workerSequence");
    }

    /**
     * Returns whether the watcher is already running on {@code backupDir}.
     *
     * @param backupDir target backup directory to check
     * @return {@code true} if the watcher thread is alive and watching {@code backupDir}
     */
    public boolean isWatching(final Path backupDir) {
        synchronized (watchLock) {
            return backupWatchThread != null
                    && backupWatchThread.isAlive()
                    && Objects.equals(watchedBackupDir, backupDir);
        }
    }

    /**
     * Resolves the host's configured auto-backup directory, or {@code null} when unavailable.
     *
     * @return resolved host backup directory path, or {@code null} if unavailable
     */
    public Path resolveHostBackupDir() {
        final PluginContext ctx = contextSupplier.get();
        if (ctx == null) {
            return null;
        }
        try {
            final EditorAutoBackupService service =
                    ctx.services().find(EditorAutoBackupService.class).orElse(null);
            if (service == null || !service.isAvailable()) {
                return null;
            }
            final Optional<String> display = service.settings().backupDirDisplay();
            if (display.isEmpty() || display.get().isBlank()) {
                return null;
            }
            return Path.of(display.get());
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    /**
     * Starts watching {@code backupDir} (or its nearest existing ancestor) on a daemon thread.
     *
     * @param backupDir target backup directory to watch
     */
    public void start(final Path backupDir) {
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

    /** Stops the active watch service and interrupts the watcher thread. */
    public void stop() {
        final WatchService service;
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

    /**
     * Registers a {@link WatchService} on {@code directory}, returning {@code null} on failure.
     *
     * @param directory directory to register for watch events
     * @return active watch registration, or {@code null} if registration fails
     */
    public WatchRegistration registerWatchDirectory(final Path directory) {
        WatchService watchService = null;
        try {
            watchService = directory.getFileSystem().newWatchService();
            final WatchKey watchKey = directory.register(
                    watchService,
                    StandardWatchEventKinds.ENTRY_CREATE,
                    StandardWatchEventKinds.ENTRY_MODIFY,
                    StandardWatchEventKinds.OVERFLOW);
            return new WatchRegistration(watchService, watchKey);
        } catch (IOException | RuntimeException failure) {
            closeWatchServiceQuietly(watchService);
            final PluginContext active = contextSupplier.get();
            if (active != null) {
                active.logger()
                        .warn("WEBDAV_AUTO_WATCH_FAILED " + failure.getClass().getSimpleName());
            }
            return null;
        }
    }

    private ActiveWatch registerNearestWatchDirectory(final Path targetBackupDir, final Path stopAtDir) {
        Path candidate = targetBackupDir;
        while (candidate != null && !candidate.equals(stopAtDir)) {
            WatchService watchService = null;
            try {
                watchService = candidate.getFileSystem().newWatchService();
                final WatchKey watchKey = candidate.register(
                        watchService,
                        StandardWatchEventKinds.ENTRY_CREATE,
                        StandardWatchEventKinds.ENTRY_MODIFY,
                        StandardWatchEventKinds.OVERFLOW);
                return new ActiveWatch(candidate, new WatchRegistration(watchService, watchKey));
            } catch (NoSuchFileException | NotDirectoryException missing) {
                closeWatchServiceQuietly(watchService);
                candidate = candidate.getParent();
            } catch (IOException | RuntimeException failure) {
                closeWatchServiceQuietly(watchService);
                final PluginContext active = contextSupplier.get();
                if (active != null) {
                    active.logger()
                            .warn("WEBDAV_AUTO_WATCH_FAILED "
                                    + failure.getClass().getSimpleName());
                }
                return null;
            }
        }
        if (stopAtDir == null) {
            final PluginContext active = contextSupplier.get();
            if (active != null) {
                active.logger().warn("WEBDAV_AUTO_WATCH_FAILED NoExistingAncestor");
            }
        }
        return null;
    }

    private static void closeWatchServiceQuietly(final WatchService watchService) {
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
        WatchService currentService = initialRegistration.watchService();
        WatchKey currentKey = initialRegistration.watchKey();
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
                        if (currentWatchDir.equals(targetBackupDir) && autoBackupSyncActive.getAsBoolean()) {
                            onBackupDetected.run();
                        }
                        continue;
                    }
                }
                final WatchKey key;
                try {
                    key = currentService.take();
                } catch (InterruptedException | ClosedWatchServiceException stopped) {
                    return;
                }
                boolean relevant = false;
                final boolean watchingTarget = currentWatchDir.equals(targetBackupDir);
                for (WatchEvent<?> event : key.pollEvents()) {
                    final WatchEvent.Kind<?> kind = event.kind();
                    if (kind == StandardWatchEventKinds.OVERFLOW) {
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
                if (watchingTarget && relevant && autoBackupSyncActive.getAsBoolean()) {
                    onBackupDetected.run();
                }
                if (!valid) {
                    return;
                }
            }
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (RuntimeException | Error failure) {
            final PluginContext active = contextSupplier.get();
            if (active != null) {
                active.logger()
                        .warn("WEBDAV_AUTO_WATCH_FAILED " + failure.getClass().getSimpleName());
            }
        } finally {
            currentKey.cancel();
            closeWatchServiceQuietly(currentService);
        }
    }
}
