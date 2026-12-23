package dev.turboism.plugin.webdavbackup;

import static dev.turboism.plugin.webdavbackup.BackupPluginTestFixtures.*;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Headless-safe coverage of the target rebuild path: the init/enable race
 * (refreshTarget before the async registerSchema completes) must retry with
 * backoff and eventually build the target, and disable() must cancel the
 * pending retries. The retry-exhaustion sequence (five backoffs, ~15.5s) is
 * covered by the interactive session, not here.
 */
final class BackupPluginTest {

    // Allow bounded headroom for async upload workers under parallel CI load.
    private static final Duration ASYNC_LOG_WAIT = Duration.ofSeconds(10);
    private static final long HISTORY_POLL_INTERVAL_MS = 20L;
    private static final long SHORT_RETRY_BACKOFF_MS = 50L;
    private static final long RETRY_SETTLE_WAIT_MS = 180L;

    private final List<BackupPlugin> plugins = new ArrayList<>();

    private HttpServer server;
    private int serverPort;
    private volatile java.util.concurrent.CountDownLatch putGate;
    private volatile int mockPutStatus = 201;

    @BeforeEach
    void startMockWebDavServer() throws IOException {
        // Random free port (0 = ephemeral); the target must be built only after
        // the server is bound and listening, so the first request never races.
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handleMockWebDav);
        server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        server.start();
        serverPort = server.getAddress().getPort();
    }

    @AfterEach
    void stopMockWebDavServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void runtimeDiscoveredArtifactsTriggerAnUploadWithoutTheScanner() throws Exception {
        final FakeContext context = new FakeContext();
        final BackupPlugin plugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable();
        final java.nio.file.Path backupDir = java.nio.file.Files.createTempDirectory("host-backup-lifecycle-");
        context.hostBackupDir = backupDir;
        java.nio.file.Files.writeString(backupDir.resolve("model_backup2026_08_08_120500.cmo3"), "host-artifact");
        applyConfig(context, plugin, autoConfig());

        // A lifecycle On state announces discovered artifacts; the plugin resolves the
        // runtime handles and uploads the ones it has not seen yet.
        plugin.onBackupLifecycle(new dev.turboism.sdk.cubism.backup.BackupLifecycleEvent.On(List.of(
                new dev.turboism.sdk.cubism.backup.BackupArtifact("model_backup2026_08_08_120500.cmo3", 12L, false))));

        assertTrue(
                context.awaitLog("WEBDAV_SYNC_UPLOAD file=model_backup2026_08_08_120500.cmo3", Duration.ofSeconds(2)),
                "a discovered artifact must reach the WebDAV target without waiting for the scanner");
    }

    @Test
    void cancelledPreWriteVetoIsReportedAsCancelled() {
        final dev.turboism.sdk.config.PluginConfigChangedEvent.Before pendingWrite =
                new dev.turboism.sdk.config.PluginConfigChangedEvent.Before(
                        "dev.turboism.plugin.webdav", "backup/webdav.cfg", java.util.Optional.of("endpoint"));

        assertFalse(BackupPlugin.isCancelledWrite(pendingWrite));

        pendingWrite.cancel("endpoint write is not allowed now");

        assertTrue(BackupPlugin.isCancelledWrite(pendingWrite));
    }

    private void handleMockWebDav(final HttpExchange exchange) throws IOException {
        // Drain the request before responding: a server that closes with an unread
        // body resets the connection and the client reports an IOException.
        exchange.getRequestBody().readAllBytes();
        switch (exchange.getRequestMethod()) {
            case "MKCOL" -> exchange.sendResponseHeaders(405, -1); // collection exists
            case "PROPFIND" -> exchange.sendResponseHeaders(207, -1);
            case "PUT" -> {
                final java.util.concurrent.CountDownLatch gate = putGate;
                if (gate != null) {
                    try {
                        gate.await(10, java.util.concurrent.TimeUnit.SECONDS);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                }
                exchange.sendResponseHeaders(mockPutStatus, -1);
            }
            default -> exchange.sendResponseHeaders(501, -1);
        }
        exchange.close();
    }

    @AfterEach
    void shutDownPlugins() {
        for (BackupPlugin plugin : plugins) {
            plugin.shutdown();
        }
        plugins.clear();
    }

    @Test
    void refreshTargetRetriesUntilTheBindingInitializes() throws Exception {
        FakeContext context = new FakeContext();
        BackupPlugin plugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable(); // registerSchema is still pending: read() yields null
        assertTrue(
                context.awaitLog("WEBDAV_TARGET_RETRY attempt=1", Duration.ofSeconds(2)),
                "a not-yet-initialized binding must schedule a bounded retry");
        context.registry.completeSchema();
        assertTrue(
                context.awaitLog("WEBDAV_TARGET_READY", Duration.ofSeconds(4)),
                "the retry (or the init completion) must build the target once the schema is registered");
        assertTrue(context.awaitLog("WebDAV backup sync binding initialized", Duration.ofSeconds(1)));
    }

    @Test
    void disableCancelsPendingTargetRetries() throws Exception {
        FakeContext context = new FakeContext();
        BackupPlugin plugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofHours(1), Duration.ofHours(2))));
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable();
        assertTrue(context.awaitLog("WEBDAV_TARGET_RETRY attempt=1", Duration.ofSeconds(2)));
        plugin.disable(); // clears the retry state; binding is disabled
        context.registry.completeSchema();
        awaitWorkerThreadExit();
        assertEquals(0, liveWorkerThreads(), "disable drains all retry workers before returning");
        assertFalse(context.hasLog("WEBDAV_TARGET_READY"), "a cancelled retry must never build the target");
        assertFalse(context.hasLog("WEBDAV_TARGET_RETRY attempt=2"), "disable must stop the retry chain");
    }

    @Test
    void enableAfterInitBuildsTheTargetWithoutRetries() throws Exception {
        FakeContext context = new FakeContext();
        BackupPlugin plugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
        plugins.add(plugin);
        plugin.init(context);
        context.registry.completeSchema();
        assertTrue(context.awaitLog("WebDAV backup sync binding initialized", Duration.ofSeconds(2)));
        plugin.enable();
        assertTrue(
                context.awaitLog("WEBDAV_TARGET_READY", Duration.ofSeconds(2)),
                "an initialized binding must build the target on enable");
        assertFalse(context.hasLog("WEBDAV_TARGET_RETRY"));
    }

    @Test
    void settingsContributionBuildsTheTargetDeterministically() throws Exception {
        FakeContext context = new FakeContext();
        BackupPlugin plugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable();
        applyConfig(context, plugin, savedConfig());
        assertTrue(
                context.awaitLog("WEBDAV_TARGET_READY", Duration.ofSeconds(2)),
                "the persisted settings must build the target from the stored keys");
        final java.nio.file.Path artifact = java.nio.file.Files.createTempFile("turboism-backup-test-", ".cmo3");
        java.nio.file.Files.writeString(artifact, "backup");
        context.backupArtifacts = List.of(TestBackupArtifactHandle.of(artifact));
        plugin.onModelSaved(new dev.turboism.sdk.cubism.ProjectContentSnapshot(
                "model:test",
                "model.cmo3",
                dev.turboism.sdk.cubism.ProjectContentKind.MODEL,
                java.util.Optional.empty(),
                List.of()));
        assertTrue(
                context.awaitLog("WEBDAV_SYNC_UPLOAD file=" + artifact.getFileName(), Duration.ofSeconds(2)),
                "the command result must reach the sync target built from the saved config");
        assertEquals(
                List.of(dev.turboism.sdk.task.PluginTaskKind.LONG_RUNNING),
                context.submittedTaskKinds,
                "save-triggered uploads must run on the long-task lane, not the 5s completion lane");
        assertFalse(context.hasLog("WEBDAV_SYNC_SKIPPED"), "a deterministic target must never be skipped");
    }

    @Test
    void rejectedUploadTaskIsDiagnosedInsteadOfRunningInline() throws Exception {
        FakeContext context = new FakeContext();
        context.rejectTasks = true;
        BackupPlugin plugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable();
        applyConfig(context, plugin, savedConfig());
        assertTrue(context.awaitLog("WEBDAV_TARGET_READY", Duration.ofSeconds(2)));
        final java.nio.file.Path artifact = java.nio.file.Files.createTempFile("turboism-backup-rejected-", ".cmo3");
        java.nio.file.Files.writeString(artifact, "backup");
        context.backupArtifacts = List.of(TestBackupArtifactHandle.of(artifact));
        plugin.onModelSaved(new dev.turboism.sdk.cubism.ProjectContentSnapshot(
                "model:test",
                "model.cmo3",
                dev.turboism.sdk.cubism.ProjectContentKind.MODEL,
                java.util.Optional.empty(),
                List.of()));
        assertTrue(context.awaitLog("WEBDAV_SYNC_REJECTED reason=RUNTIME_UNAVAILABLE", Duration.ofSeconds(2)));
        assertFalse(
                context.hasLog("WEBDAV_SYNC_UPLOAD"),
                "a rejected task must not fall back to uploading on the completion lane");
    }

    @Test
    void uploadRebuildsANulledTargetFromTheLastSavedConfig() throws Exception {
        FakeContext context = new FakeContext();
        BackupPlugin plugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable();
        applyConfig(context, plugin, savedConfig());
        assertTrue(context.awaitLog("WEBDAV_TARGET_READY", Duration.ofSeconds(2)));
        // An unreadable store clears the target; the next save must still upload by
        // rebuilding from the last configuration the plugin observed.
        context.registry.failReads = true;
        plugin.refreshTarget();
        assertFalse(context.hasLog("WEBDAV_SYNC_SKIPPED"), "clearing the target alone must not run an upload");
        final java.nio.file.Path artifact = java.nio.file.Files.createTempFile("turboism-backup-lazy-", ".cmo3");
        java.nio.file.Files.writeString(artifact, "backup");
        context.backupArtifacts = List.of(TestBackupArtifactHandle.of(artifact));
        plugin.onModelSaved(new dev.turboism.sdk.cubism.ProjectContentSnapshot(
                "model:test",
                "model.cmo3",
                dev.turboism.sdk.cubism.ProjectContentKind.MODEL,
                java.util.Optional.empty(),
                List.of()));
        assertTrue(
                context.awaitLog("WEBDAV_TARGET_LAZY_REBUILT", ASYNC_LOG_WAIT),
                "a nulled target must be rebuilt lazily from the last saved config");
        assertTrue(context.awaitLog("WEBDAV_SYNC_UPLOAD file=" + artifact.getFileName(), ASYNC_LOG_WAIT));
        assertFalse(context.hasLog("WEBDAV_SYNC_SKIPPED"), "the lazy rebuild must prevent the skip path");
    }

    @Test
    void storedTriggerModeIsLoggedAndAutoModeIgnoresEvents() throws Exception {
        FakeContext context = new FakeContext();
        BackupPlugin plugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable();
        applyConfig(context, plugin, autoConfig());
        assertTrue(
                context.awaitLog("WEBDAV_TRIGGER_MODE mode=AUTO_BACKUP_SYNC", Duration.ofSeconds(2)),
                "the trigger mode must be logged");
        context.bus.publish(completedEvent());
        // publish() dispatches synchronously and an upload is submitted before the handler returns
        assertTrue(context.submittedTaskKinds.isEmpty(), "AUTO_BACKUP_SYNC must not submit an upload task");
        assertFalse(
                context.hasLog("WEBDAV_SYNC_UPLOAD"),
                "AUTO_BACKUP_SYNC must not react to BackupCompletedEvent (the scanner owns it)");
    }

    @Test
    void autoBackupScanUploadsNewHostArtifactsWithoutDeletingThem() throws Exception {
        FakeContext context = new FakeContext();
        BackupPlugin plugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable();
        java.nio.file.Path backupDir = java.nio.file.Files.createTempDirectory("host-backup-");
        context.hostBackupDir = backupDir;
        java.nio.file.Files.writeString(backupDir.resolve("model_backup2026_08_08_120000.cmo3"), "host-artifact");
        applyConfig(context, plugin, autoConfig());
        plugin.scanOnce();
        assertTrue(
                context.awaitLog("WEBDAV_SYNC_UPLOAD file=model_backup2026_08_08_120000.cmo3", Duration.ofSeconds(2)),
                "the scanner must upload a new host artifact");
        assertTrue(
                java.nio.file.Files.exists(backupDir.resolve("model_backup2026_08_08_120000.cmo3")),
                "AUTO_BACKUP_SYNC must never delete host artifacts");
        int uploads = (int) context.logger.messages().stream()
                .filter(line -> line.startsWith("WEBDAV_SYNC_UPLOAD"))
                .count();
        plugin.scanOnce();
        assertEquals(
                uploads,
                (int) context.logger.messages().stream()
                        .filter(line -> line.startsWith("WEBDAV_SYNC_UPLOAD"))
                        .count(),
                "the dedup set must skip an already scanned artifact");
    }

    @Test
    void successfulRefreshTargetCancelsPendingRetryBeforeDedupReset() throws Exception {
        final FakeContext context = new FakeContext();
        final BackupPlugin plugin = new BackupPlugin(
                new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(SHORT_RETRY_BACKOFF_MS), Duration.ofHours(1))));
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable();
        assertTrue(context.awaitLog("WEBDAV_TARGET_RETRY attempt=1", Duration.ofSeconds(2)));

        context.seed(autoConfig());
        assertTrue(context.awaitLog("WEBDAV_TARGET_READY", Duration.ofSeconds(2)));
        Thread.sleep(RETRY_SETTLE_WAIT_MS);

        final long readyCount = context.logger.messages().stream()
                .filter(line -> line.startsWith("WEBDAV_TARGET_READY"))
                .count();
        assertEquals(1L, readyCount, "a succeeded refreshTarget must cancel any queued retry timer");
    }

    @Test
    void lateSaveCompletionAfterShutdownDoesNotReenterPluginState() throws Exception {
        final FakeContext context = new FakeContext();
        final CompletableFuture<dev.turboism.sdk.cubism.backup.BackupRunResult> pending = new CompletableFuture<>();
        context.backupAfterSave = pending;
        final BackupPlugin plugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
        plugins.add(plugin);
        plugin.init(context);
        context.registry.completeSchema();
        assertTrue(context.awaitLog("WebDAV backup sync binding initialized", Duration.ofSeconds(2)));
        plugin.enable();
        plugin.onModelSaved(new dev.turboism.sdk.cubism.ProjectContentSnapshot(
                "model:test",
                "model.cmo3",
                dev.turboism.sdk.cubism.ProjectContentKind.MODEL,
                java.util.Optional.empty(),
                List.of()));
        plugin.shutdown();
        plugins.remove(plugin);

        assertDoesNotThrow(() -> pending.completeExceptionally(new IllegalStateException("late completion")));
        // CompletableFuture completion invokes the registered callback synchronously.
        assertFalse(context.hasLog("SAVE_BACKUP_FAILED"));
    }

    @Test
    void saveTriggeredTempArtifactsAreDeletedAfterTheEvent() throws Exception {
        FakeContext context = new FakeContext();
        BackupPlugin plugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable();
        applyConfig(context, plugin, savedConfig());
        java.nio.file.Path tempDir = java.nio.file.Files.createTempDirectory("turboism-backup-");
        java.nio.file.Path artifact = tempDir.resolve("model_backup2026_08_08_120000.cmo3");
        java.nio.file.Files.writeString(artifact, "temp-content");
        context.backupArtifacts = List.of(TestBackupArtifactHandle.of(artifact));
        plugin.onModelSaved(new dev.turboism.sdk.cubism.ProjectContentSnapshot(
                "model:test",
                "model.cmo3",
                dev.turboism.sdk.cubism.ProjectContentKind.MODEL,
                java.util.Optional.empty(),
                List.of()));
        assertTrue(
                context.awaitLog("WEBDAV_TEMP_CLEANUP file=model_backup2026_08_08_120000.cmo3", Duration.ofSeconds(2)),
                "the temp artifact must be cleaned up after the upload attempt");
        assertFalse(java.nio.file.Files.exists(artifact), "the save-triggered temp file must be deleted");
    }

    @Test
    void disableDiscardsPendingTempArtifactsWhileAnUploadIsInFlight() throws Exception {
        FakeContext context = new FakeContext();
        BackupPlugin plugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable();
        applyConfig(context, plugin, savedConfig());
        java.nio.file.Path tempDir = java.nio.file.Files.createTempDirectory("turboism-backup-");
        java.nio.file.Path artifact = tempDir.resolve("model_backup2026_08_08_120000.cmo3");
        java.nio.file.Files.writeString(artifact, "temp-content");
        context.backupArtifacts = List.of(TestBackupArtifactHandle.of(artifact));
        putGate = new java.util.concurrent.CountDownLatch(1);
        try {
            plugin.onModelSaved(new dev.turboism.sdk.cubism.ProjectContentSnapshot(
                    "model:test",
                    "model.cmo3",
                    dev.turboism.sdk.cubism.ProjectContentKind.MODEL,
                    java.util.Optional.empty(),
                    List.of()));
            assertTrue(
                    context.awaitLog("WEBDAV_SYNC_UPLOAD file=", Duration.ofSeconds(2)),
                    "the upload task must be in flight so the artifact stays pending");
            // The plugin's static permission grant list is still in effect at
            // disable() time, so the permission-checked discard succeeds.
            plugin.disable();
            assertTrue(
                    context.hasLog("WEBDAV_TEMP_CLEANUP file=model_backup2026_08_08_120000.cmo3"),
                    "disable must discard the pending temp artifact");
            assertFalse(java.nio.file.Files.exists(artifact), "the pending temp file must be deleted during disable");
        } finally {
            putGate.countDown();
            putGate = null;
        }
    }

    @Test
    void disableTerminatesEveryPluginWorkerThread() throws Exception {
        FakeContext context = new FakeContext();
        BackupPlugin plugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable();
        applyConfig(context, plugin, savedConfig());
        assertTrue(context.awaitLog("WEBDAV_TARGET_READY", Duration.ofSeconds(2)));
        // A completed upload guarantees the reader pool spawned its threads.
        java.nio.file.Path artifact = java.nio.file.Files.createTempFile("turboism-backup-threads-", ".cmo3");
        java.nio.file.Files.writeString(artifact, "backup");
        context.backupArtifacts = List.of(TestBackupArtifactHandle.of(artifact));
        plugin.onModelSaved(new dev.turboism.sdk.cubism.ProjectContentSnapshot(
                "model:test",
                "model.cmo3",
                dev.turboism.sdk.cubism.ProjectContentKind.MODEL,
                java.util.Optional.empty(),
                List.of()));
        assertTrue(
                context.awaitLog("WEBDAV_SYNC_COMPLETED", Duration.ofSeconds(4)),
                "the upload must finish so the reader threads demonstrably ran");
        assertTrue(liveWorkerThreads() > 0, "plugin worker threads must exist while enabled");

        plugin.disable();
        plugins.remove(plugin);

        awaitWorkerThreadExit();
        assertEquals(0, liveWorkerThreads(), "no plugin worker thread may survive disable()");
    }

    @Test
    void settingsContributionFailureDuringEnableRollsBackTheActionAndWorkers() throws Exception {
        final java.util.concurrent.atomic.AtomicInteger actionsRevoked =
                new java.util.concurrent.atomic.AtomicInteger();
        final dev.turboism.sdk.action.ActionRegistry actionRegistry = (id, action) -> actionsRevoked::incrementAndGet;
        // RecordingUiHost keeps the SDK default contributeSettings, which rejects every
        // contribution: the settings surface refuses the plugin's controls.
        final FakeContext context = new FakeContext(actionRegistry, new dev.turboism.test.ui.RecordingUiHost());
        final BackupPlugin plugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
        plugins.add(plugin);
        plugin.init(context);

        org.junit.jupiter.api.Assertions.assertThrows(UnsupportedOperationException.class, plugin::enable);
        assertFalse(plugin.isEnabled(), "plugin must not remain enabled on failure");
        assertEquals(2, actionsRevoked.get(), "registered actions must be revoked on partial enable failure");
    }

    @Test
    void connectionTestProbesTheStoredEndpointAndReportsThroughTheRuntimeDialog() throws Exception {
        final SettingsHost ui = new SettingsHost();
        final FakeContext context = new FakeContext(null, ui);
        final BackupPlugin plugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable();
        applyConfig(context, plugin, savedConfig());
        assertEquals(14, ui.settings.size(), "the plugin must contribute its Plugin Settings controls");

        plugin.testConnection(ui);

        assertTrue(awaitDialog(ui), "the connection result must reach the runtime dialog");
        assertEquals(BackupPlugin.CONNECTION_DIALOG_ID, ui.dialogs.get(0).id());
        assertEquals(
                "settings.test-result.connected",
                ui.dialogs.get(0).body(),
                "a reachable endpoint reports the connected text");
    }

    @Test
    void connectionTestReportsAnUnreadableConfigurationInsteadOfProbing() throws Exception {
        final SettingsHost ui = new SettingsHost();
        final FakeContext context = new FakeContext(null, ui);
        final BackupPlugin plugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable(); // registerSchema stays pending: no readable endpoint exists yet

        plugin.testConnection(ui);

        assertTrue(awaitDialog(ui), "the unavailable result must still reach the dialog");
        assertEquals("settings.test-result.unavailable", ui.dialogs.get(0).body());
    }

    @Test
    void saveBackupFailureNotifiesStatusBarAndRecordsSyncHistory() throws Exception {
        final SettingsHost ui = new SettingsHost();
        final FakeContext context = new FakeContext(null, ui);
        context.backupAfterSave = CompletableFuture.failedFuture(new IllegalStateException("disk full"));
        final BackupPlugin plugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable();
        applyConfig(context, plugin, savedConfig());

        plugin.onModelSaved(new dev.turboism.sdk.cubism.ProjectContentSnapshot(
                "model:test",
                "haru_v4.cmo3",
                dev.turboism.sdk.cubism.ProjectContentKind.MODEL,
                java.util.Optional.empty(),
                List.of()));

        assertTrue(context.awaitLog("SAVE_BACKUP_FAILED", Duration.ofSeconds(2)));
        assertTrue(awaitNotification(ui), "save backup failure must notify the status bar");
        assertEquals("ERROR", ui.notifications.get(0).severity());
        assertEquals(
                BackupPlugin.STATUS_NOTIFICATION_ID, ui.notifications.get(0).id());
        assertEquals(1, plugin.syncHistory().snapshot().size());
        assertEquals(
                dev.turboism.plugin.webdavbackup.application.WebDavSyncEvent.Status.FAILED,
                plugin.syncHistory().snapshot().get(0).status());
        assertEquals("haru_v4.cmo3", plugin.syncHistory().snapshot().get(0).fileName());
    }

    @Test
    void rejectedUploadTaskNotifiesStatusBarAndRecordsSyncHistory() throws Exception {
        final SettingsHost ui = new SettingsHost();
        final FakeContext context = new FakeContext(null, ui);
        context.rejectTasks = true;
        final BackupPlugin plugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable();
        applyConfig(context, plugin, savedConfig());
        assertTrue(context.awaitLog("WEBDAV_TARGET_READY", Duration.ofSeconds(2)));

        final java.nio.file.Path artifact = java.nio.file.Files.createTempFile("turboism-rejected-status-", ".cmo3");
        java.nio.file.Files.writeString(artifact, "backup");
        context.backupArtifacts = List.of(TestBackupArtifactHandle.of(artifact));
        plugin.onModelSaved(new dev.turboism.sdk.cubism.ProjectContentSnapshot(
                "model:test",
                "model.cmo3",
                dev.turboism.sdk.cubism.ProjectContentKind.MODEL,
                java.util.Optional.empty(),
                List.of()));

        assertTrue(context.awaitLog("WEBDAV_SYNC_REJECTED", Duration.ofSeconds(2)));
        assertTrue(awaitNotification(ui), "rejected upload must notify the status bar");
        assertEquals("ERROR", ui.notifications.get(0).severity());
        assertFalse(plugin.syncHistory().snapshot().isEmpty());
        assertEquals(
                dev.turboism.plugin.webdavbackup.application.WebDavSyncEvent.Status.FAILED,
                plugin.syncHistory().snapshot().get(0).status());
    }

    @Test
    void failedUploadNotifiesStatusBarRecordsHistoryAndRetrySucceeds() throws Exception {
        final SettingsHost ui = new SettingsHost();
        final FakeContext context = new FakeContext(null, ui);
        final BackupPlugin plugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable();
        final java.nio.file.Path backupDir = java.nio.file.Files.createTempDirectory("host-backup-retry-");
        context.hostBackupDir = backupDir;
        java.nio.file.Files.writeString(backupDir.resolve("haru_backup2026_08_08_120000.cmo3"), "host-artifact");
        // Set the failure status before starting the auto-backup scanner so its initial scan cannot pass.
        mockPutStatus = 401;
        applyConfig(context, plugin, autoConfig());
        assertTrue(context.awaitLog("WEBDAV_TARGET_READY", Duration.ofSeconds(2)));

        plugin.scanOnce();

        assertTrue(context.awaitLog("WEBDAV_SYNC_FAILED", ASYNC_LOG_WAIT));
        assertTrue(awaitNotification(ui), "failed remote sync must notify the status bar");
        assertEquals("ERROR", ui.notifications.get(0).severity());
        assertFalse(
                ui.notifications.get(0).message().contains("pw"), "status notification must never contain password");

        final var failedEvents = plugin.syncHistory().failedEvents();
        assertEquals(1, failedEvents.size());
        assertTrue(failedEvents.get(0).retryable());

        // Fix server status and retry the failed event.
        mockPutStatus = 201;
        plugin.retrySyncEvent(failedEvents.get(0).id());

        assertTrue(context.awaitLog("WEBDAV_SYNC_COMPLETED files=1", ASYNC_LOG_WAIT));
        // Wait for history recording that completes immediately after the completion log line.
        final long historyDeadline = System.nanoTime() + ASYNC_LOG_WAIT.toNanos();
        while (System.nanoTime() < historyDeadline
                && plugin.syncHistory().snapshot().get(0).status()
                        != dev.turboism.plugin.webdavbackup.application.WebDavSyncEvent.Status.SUCCESS) {
            Thread.sleep(HISTORY_POLL_INTERVAL_MS);
        }
        assertEquals(
                dev.turboism.plugin.webdavbackup.application.WebDavSyncEvent.Status.SUCCESS,
                plugin.syncHistory().snapshot().get(0).status());
    }

    @Test
    void openBackupWindowCreatesAndDisposesCleanlyOnDisable() throws Exception {
        if (java.awt.GraphicsEnvironment.isHeadless()) {
            return;
        }
        final SettingsHost ui = new SettingsHost();
        final FakeContext context = new FakeContext(null, ui);
        final BackupPlugin plugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable();
        applyConfig(context, plugin, savedConfig());

        plugin.openBackupWindow();
        javax.swing.SwingUtilities.invokeAndWait(() -> {});

        final var window = plugin.backupWindowForTests();
        assertTrue(window != null, "openBackupWindow must create WebDavBackupWindow when not headless");
        assertTrue(window.dialogForTests().isDisplayable());

        plugin.disable();
        javax.swing.SwingUtilities.invokeAndWait(() -> {});
        assertFalse(window.dialogForTests().isDisplayable(), "disable must dispose WebDavBackupWindow");
    }

    @Test
    void openBackupWindowTriggersSingleAsyncLoadAndSaveRefreshesTargetOffEdt() throws Exception {
        if (java.awt.GraphicsEnvironment.isHeadless()) {
            return;
        }
        final java.util.concurrent.atomic.AtomicInteger readCount = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger completedReads =
                new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger completedWrites =
                new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicReference<java.util.concurrent.CompletableFuture<Void>> readGate =
                new java.util.concurrent.atomic.AtomicReference<>(
                        java.util.concurrent.CompletableFuture.completedFuture(null));
        final java.util.concurrent.ScheduledExecutorService ioLane =
                java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
                    final Thread t = new Thread(r, "test-delayed-config-io");
                    t.setDaemon(true);
                    return t;
                });
        try {
            final SettingsHost ui = new SettingsHost();
            final BackupPluginTestFixtures.GatedRegistry delayedRegistry =
                    new BackupPluginTestFixtures.GatedRegistry() {
                        @Override
                        public <T>
                                java.util.concurrent.CompletionStage<dev.turboism.sdk.config.ConfigReadResult<T>> read(
                                        final dev.turboism.sdk.config.ConfigKey<T> key) {
                            readCount.incrementAndGet();
                            final var result = super.read(key);
                            final var gate = readGate.get();
                            final var delayed = new java.util.concurrent.CompletableFuture<
                                    dev.turboism.sdk.config.ConfigReadResult<T>>();
                            gate.thenRun(() -> ioLane.schedule(
                                    () -> result.whenComplete((v, err) -> {
                                        completedReads.incrementAndGet();
                                        if (err != null) {
                                            delayed.completeExceptionally(err);
                                        } else {
                                            delayed.complete(v);
                                        }
                                    }),
                                    100L,
                                    java.util.concurrent.TimeUnit.MILLISECONDS));
                            return delayed;
                        }

                        @Override
                        public <T>
                                java.util.concurrent.CompletionStage<dev.turboism.sdk.config.ConfigWriteResult> write(
                                        final dev.turboism.sdk.config.ConfigKey<T> key,
                                        final T value,
                                        final long expectedRevision) {
                            final var delayed = new java.util.concurrent.CompletableFuture<
                                    dev.turboism.sdk.config.ConfigWriteResult>();
                            ioLane.schedule(
                                    () -> super.write(key, value, expectedRevision)
                                            .whenComplete((v, err) -> {
                                                completedWrites.incrementAndGet();
                                                if (err != null) {
                                                    delayed.completeExceptionally(err);
                                                } else {
                                                    delayed.complete(v);
                                                }
                                            }),
                                    100L,
                                    java.util.concurrent.TimeUnit.MILLISECONDS);
                            return delayed;
                        }
                    };
            final FakeContext context = new FakeContext(
                    new dev.turboism.test.plugin.RecordingPluginLogger(),
                    delayedRegistry,
                    new dev.turboism.test.event.RecordingEventBus(),
                    null,
                    ui);
            final BackupPlugin plugin =
                    new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
            plugins.add(plugin);
            plugin.init(context);
            context.seed(savedConfig());
            plugin.enable();
            assertTrue(context.awaitLog("WEBDAV_TARGET_READY", Duration.ofSeconds(5)));

            // Gate subsequent reads so openBackupWindow() must return while all 10 reads are still in flight.
            final var openReadGate = new java.util.concurrent.CompletableFuture<Void>();
            readGate.set(openReadGate);
            readCount.set(0);
            completedReads.set(0);
            completedWrites.set(0);

            final var completedReadsAtOpenReturn = new java.util.concurrent.atomic.AtomicInteger(-1);
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                plugin.openBackupWindow();
                completedReadsAtOpenReturn.set(completedReads.get());
            });
            assertTrue(plugin.backupWindowForTests() != null, "openBackupWindow must create the window");
            assertEquals(
                    0,
                    completedReadsAtOpenReturn.get(),
                    "openBackupWindow must not block the Swing EDT waiting for config reads");
            assertEquals(
                    10, readCount.get(), "first open must trigger exactly 1 config snapshot (10 key reads), not 20");

            // Release gated reads and wait for the async config snapshot to populate the form.
            openReadGate.complete(null);
            final var window = plugin.backupWindowForTests();
            final var populated = new java.util.concurrent.atomic.AtomicBoolean();
            final long loadDeadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
            while (System.nanoTime() < loadDeadline) {
                javax.swing.SwingUtilities.invokeAndWait(() -> {
                    final var userField =
                            findComponent(window.dialogForTests(), "webdav.username", javax.swing.JTextField.class);
                    populated.set("alice".equals(userField.getText()));
                });
                if (populated.get()) {
                    break;
                }
                Thread.sleep(20L);
            }
            assertTrue(populated.get(), "async config load must populate username field");
            assertEquals(
                    10, readCount.get(), "first open must still have triggered only 1 config snapshot (10 key reads)");

            final long targetReadyBeforeSave = context.logger.messages().stream()
                    .filter(line -> line.contains("WEBDAV_TARGET_READY"))
                    .count();
            // Save updated username and verify EDT returns immediately and refreshTarget runs on success.
            final var saveClickElapsedMs = new java.util.concurrent.atomic.AtomicLong();
            final var completedWritesAtSaveReturn = new java.util.concurrent.atomic.AtomicInteger(-1);
            final var saveDisabledDuringIo = new java.util.concurrent.atomic.AtomicBoolean();
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                final var userField =
                        findComponent(window.dialogForTests(), "webdav.username", javax.swing.JTextField.class);
                final var saveBtn =
                        findComponent(window.dialogForTests(), "webdav.saveSettings", javax.swing.JButton.class);
                userField.setText("bob");
                final long start = System.nanoTime();
                saveBtn.doClick();
                saveClickElapsedMs.set(
                        Duration.ofNanos(System.nanoTime() - start).toMillis());
                completedWritesAtSaveReturn.set(completedWrites.get());
                saveDisabledDuringIo.set(!saveBtn.isEnabled());
            });
            assertEquals(
                    0,
                    completedWritesAtSaveReturn.get(),
                    "Save click must not block the Swing EDT waiting for config writes");
            assertTrue(
                    saveClickElapsedMs.get() < 500L,
                    "Save click must return promptly on Swing EDT, took " + saveClickElapsedMs.get() + " ms");
            assertTrue(saveDisabledDuringIo.get(), "Save button must disable while async save is in flight");

            final long saveDeadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
            final var saveCompleted = new java.util.concurrent.atomic.AtomicBoolean();
            while (System.nanoTime() < saveDeadline) {
                javax.swing.SwingUtilities.invokeAndWait(() -> {
                    final var saveBtn =
                            findComponent(window.dialogForTests(), "webdav.saveSettings", javax.swing.JButton.class);
                    saveCompleted.set(saveBtn.isEnabled());
                });
                if (saveCompleted.get()) {
                    break;
                }
                Thread.sleep(25L);
            }
            assertTrue(saveCompleted.get(), "Save button must re-enable after async save completes");
            assertEquals(
                    "bob",
                    delayedRegistry
                            .get(dev.turboism.plugin.webdavbackup.application.WebDavConfigSchema.USERNAME)
                            .orElseThrow());
            final long refreshDeadline =
                    System.nanoTime() + Duration.ofSeconds(5).toNanos();
            while (System.nanoTime() < refreshDeadline
                    && context.logger.messages().stream()
                                    .filter(line -> line.contains("WEBDAV_TARGET_READY"))
                                    .count()
                            <= targetReadyBeforeSave) {
                Thread.sleep(25L);
            }
            assertTrue(
                    context.logger.messages().stream()
                                    .filter(line -> line.contains("WEBDAV_TARGET_READY"))
                                    .count()
                            > targetReadyBeforeSave,
                    "successful async save must trigger refreshTarget()");

            plugin.disable();
            javax.swing.SwingUtilities.invokeAndWait(() -> {});
        } finally {
            ioLane.shutdownNow();
        }
    }

    private static <T extends java.awt.Component> T findComponent(
            final java.awt.Container root, final String name, final Class<T> type) {
        for (java.awt.Component child : root.getComponents()) {
            if (name.equals(child.getName()) && type.isInstance(child)) {
                return type.cast(child);
            }
            if (child instanceof java.awt.Container container) {
                final T found = findComponent(container, name, type);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /** Live threads owned by plugin worker executors. */
    private static List<Thread> workerThreads() {
        final List<Thread> threads = new ArrayList<>();
        for (final Thread thread : Thread.getAllStackTraces().keySet()) {
            final String name = thread.getName();
            if (thread.isAlive()
                    && (name.startsWith("webdav-upload-reader-") || name.startsWith("turboism-webdav-tasks-"))) {
                threads.add(thread);
            }
        }
        return threads;
    }

    private static int liveWorkerThreads() {
        return workerThreads().size();
    }

    /**
     * An executor reports itself terminated before its last worker thread has finished
     * exiting, so a returned {@code disable()} only guarantees the pool is terminated;
     * joining the threads is the exact signal that they are gone.
     */
    private static void awaitWorkerThreadExit() throws InterruptedException {
        final long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        for (final Thread thread : workerThreads()) {
            final long remainingMillis =
                    Duration.ofNanos(deadline - System.nanoTime()).toMillis();
            if (remainingMillis <= 0) {
                return;
            }
            thread.join(remainingMillis);
        }
    }

    /** Stores {@code config} through the fake registry and rebuilds the plugin target from it. */
    private static void applyConfig(
            final FakeContext context,
            final BackupPlugin plugin,
            final dev.turboism.plugin.webdavbackup.webdav.WebDavConfig config) {
        context.seed(config);
        plugin.refreshTarget();
    }

    private static boolean awaitDialog(final SettingsHost ui) throws InterruptedException {
        final long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (System.nanoTime() < deadline) {
            if (!ui.dialogs.isEmpty()) {
                return true;
            }
            Thread.sleep(HISTORY_POLL_INTERVAL_MS);
        }
        return !ui.dialogs.isEmpty();
    }

    // Wait for status notifications emitted immediately after the failure log line on worker threads.
    private static boolean awaitNotification(final SettingsHost ui) throws InterruptedException {
        final long deadline = System.nanoTime() + ASYNC_LOG_WAIT.toNanos();
        while (System.nanoTime() < deadline) {
            if (!ui.notifications.isEmpty()) {
                return true;
            }
            Thread.sleep(HISTORY_POLL_INTERVAL_MS);
        }
        return !ui.notifications.isEmpty();
    }

    /** UI host that accepts settings contributions and records runtime dialogs. */
    private static final class SettingsHost extends dev.turboism.test.ui.RecordingUiHost {
        final List<dev.turboism.sdk.ui.settings.SettingsContribution> settings =
                new java.util.concurrent.CopyOnWriteArrayList<>();

        @Override
        public dev.turboism.sdk.plugin.Registration contributeSettings(
                final dev.turboism.sdk.ui.settings.SettingsContribution contribution) {
            settings.add(contribution);
            return () -> settings.remove(contribution);
        }
    }

    private dev.turboism.plugin.webdavbackup.webdav.WebDavConfig autoConfig() {
        return new dev.turboism.plugin.webdavbackup.webdav.WebDavConfig(
                true,
                java.net.URI.create("http://127.0.0.1:" + serverPort),
                "alice",
                "pw",
                "/backup",
                true,
                2,
                500L,
                30,
                dev.turboism.plugin.webdavbackup.webdav.WebDavConfig.RemoteTrigger.AUTO_BACKUP_SYNC);
    }

    private dev.turboism.plugin.webdavbackup.webdav.WebDavConfig savedConfig() {
        return new dev.turboism.plugin.webdavbackup.webdav.WebDavConfig(
                true,
                java.net.URI.create("http://127.0.0.1:" + serverPort),
                "alice",
                "pw",
                "/backup",
                true,
                2,
                500L,
                30);
    }

    private static dev.turboism.sdk.cubism.backup.BackupCompletedEvent completedEvent() {
        return new dev.turboism.sdk.cubism.backup.BackupCompletedEvent(
                1_000L,
                List.of(new dev.turboism.sdk.cubism.backup.BackupArtifact("model_backup.cmo3", 128L, false)),
                List.of(new dev.turboism.sdk.cubism.backup.BackupDocumentStatus("model.cmo3", 1_000L, 900L, false)));
    }

    /** Recording plugin context with a gated config registry. */
}
