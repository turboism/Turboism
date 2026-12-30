package dev.turboism.plugin.webdavbackup.ui;

import dev.turboism.plugin.webdavbackup.application.RemoteBackupRestoreWriter;
import dev.turboism.plugin.webdavbackup.application.WebDavConfigWriter;
import dev.turboism.plugin.webdavbackup.application.WebDavErrorMapper;
import dev.turboism.plugin.webdavbackup.application.WebDavSyncHistory;
import dev.turboism.plugin.webdavbackup.webdav.RemoteBackupEntry;
import dev.turboism.plugin.webdavbackup.webdav.WebDavConfig;
import dev.turboism.plugin.webdavbackup.webdav.WebDavSyncTarget;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.storage.StoragePath;
import dev.turboism.sdk.storage.StorageRoot;
import dev.turboism.sdk.task.PluginTaskKind;
import dev.turboism.sdk.task.PluginTaskPriority;
import dev.turboism.sdk.task.PluginTaskRequest;
import dev.turboism.sdk.task.TaskId;
import dev.turboism.sdk.task.TaskSubmission;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.UiScheduler;
import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/** Coordinates the WebDAV Backup window lifecycle and remote list/restore/probe actions. */
public final class WebDavBackupWindowCoordinator {

    /** Callbacks into the owning plugin for configuration, retries, and lifecycle state. */
    public interface Host {
        boolean isEnabled();

        PluginContext currentContext();

        void refreshTarget();

        void retrySyncEvent(long eventId);

        void retryFailedEvents();

        UiHostCapabilityService uiHost(PluginContext active);
    }

    private final Host host;
    private final WebDavSyncHistory syncHistory;
    private final AtomicLong uploadSequence;
    private final String restoredSubdir;

    private final Object windowLock = new Object();
    private UiScheduler cachedUiScheduler;
    private PluginLogger cachedLogger;
    private long windowGeneration;
    private WebDavBackupWindow backupWindow;

    public WebDavBackupWindowCoordinator(
            final Host host,
            final WebDavSyncHistory syncHistory,
            final AtomicLong uploadSequence,
            final String restoredSubdir) {
        this.host = Objects.requireNonNull(host, "host");
        this.syncHistory = Objects.requireNonNull(syncHistory, "syncHistory");
        this.uploadSequence = Objects.requireNonNull(uploadSequence, "uploadSequence");
        this.restoredSubdir = Objects.requireNonNull(restoredSubdir, "restoredSubdir");
    }

    public void bindUiRuntime(final UiScheduler scheduler, final PluginLogger logger) {
        synchronized (windowLock) {
            cachedUiScheduler = scheduler;
            cachedLogger = logger;
        }
    }

    public void clearUiRuntime() {
        synchronized (windowLock) {
            cachedUiScheduler = null;
            cachedLogger = null;
        }
    }

    public WebDavBackupWindow backupWindowForTests() {
        synchronized (windowLock) {
            return backupWindow;
        }
    }

    /**
     * Opens (or brings to front) the plugin-owned {@link WebDavBackupWindow}.
     * Fails closed in headless JVMs and rejects stale opens across disable/reload.
     */
    public void openBackupWindow() {
        final long openGeneration;
        final UiScheduler scheduler;
        final PluginLogger logger;
        synchronized (windowLock) {
            if (!host.isEnabled()) {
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
                if (!host.isEnabled() || windowGeneration != openGeneration) {
                    return;
                }
                final PluginContext ctx = host.currentContext();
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

    public void disposeWindow() {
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
                                host.refreshTarget();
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
                host.retrySyncEvent(eventId);
            }

            @Override
            public void retryAllFailed() {
                host.retryFailedEvents();
            }

            @Override
            public void listRemoteBackups(
                    final WebDavConfig candidate, final Consumer<WebDavBackupWindow.RemoteListResult> onResult) {
                WebDavBackupWindowCoordinator.this.listRemoteBackups(candidate, onResult);
            }

            @Override
            public void restoreRemoteBackup(
                    final WebDavConfig candidate,
                    final RemoteBackupEntry entry,
                    final Consumer<WebDavBackupWindow.RestoreResult> onResult) {
                WebDavBackupWindowCoordinator.this.restoreRemoteBackup(candidate, entry, onResult);
            }

            @Override
            public WebDavBackupWindow.OpenDirectoryResult openRestoredDirectory() {
                return WebDavBackupWindowCoordinator.this.openRestoredDirectory();
            }
        };
    }

    public void listRemoteBackups(
            final WebDavConfig candidate, final Consumer<WebDavBackupWindow.RemoteListResult> onResult) {
        Objects.requireNonNull(candidate, "candidate");
        Objects.requireNonNull(onResult, "onResult");
        final PluginContext active = host.currentContext();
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

    public void restoreRemoteBackup(
            final WebDavConfig candidate,
            final RemoteBackupEntry entry,
            final Consumer<WebDavBackupWindow.RestoreResult> onResult) {
        Objects.requireNonNull(candidate, "candidate");
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(onResult, "onResult");
        final PluginContext active = host.currentContext();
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
                                final Path restoreDir = active.paths().dataDir().resolve(restoredSubdir);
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

    public WebDavBackupWindow.OpenDirectoryResult openRestoredDirectory() {
        final PluginContext active = host.currentContext();
        if (active == null) {
            return new WebDavBackupWindow.OpenDirectoryResult(false, "", "WebDAV plugin is not active.");
        }
        final Path restoreDir = active.paths().dataDir().resolve(restoredSubdir);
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
        final UiHostCapabilityService ui = host.uiHost(active);
        if (ui == null) {
            return new WebDavBackupWindow.OpenDirectoryResult(
                    false,
                    restoreDirText,
                    active.localization().format("window.status.open-restored-dir-unavailable", restoreDirText));
        }
        try {
            ui.openDirectory(new StoragePath(StorageRoot.DATA, restoredSubdir));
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

    private void openRestoredDirectoryQuietly(final PluginContext active) {
        final UiHostCapabilityService ui = host.uiHost(active);
        if (ui == null) {
            return;
        }
        try {
            ui.openDirectory(new StoragePath(StorageRoot.DATA, restoredSubdir));
        } catch (ThreadDeath | VirtualMachineError fatal) {
            throw fatal;
        } catch (RuntimeException | Error failure) {
            active.logger()
                    .warn("WEBDAV_RESTORE_OPEN_DIR_FAILED " + failure.getClass().getSimpleName());
        }
    }

    public void probeConnection(
            final WebDavConfig candidate, final Consumer<WebDavBackupWindow.ProbeResult> onResult) {
        Objects.requireNonNull(candidate, "candidate");
        Objects.requireNonNull(onResult, "onResult");
        final PluginContext active = host.currentContext();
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
}
