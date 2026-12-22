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

    private final List<BackupPlugin> plugins = new ArrayList<>();

    private HttpServer server;
    private int serverPort;
    private volatile java.util.concurrent.CountDownLatch putGate;
    private volatile int forcedStatusCode = 0;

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
        final int forced = forcedStatusCode;
        if (forced > 0) {
            exchange.sendResponseHeaders(forced, -1);
            exchange.close();
            return;
        }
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
                exchange.sendResponseHeaders(201, -1);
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
                context.awaitLog("WEBDAV_TARGET_LAZY_REBUILT", Duration.ofSeconds(2)),
                "a nulled target must be rebuilt lazily from the last saved config");
        assertTrue(context.awaitLog("WEBDAV_SYNC_UPLOAD file=" + artifact.getFileName(), Duration.ofSeconds(2)));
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
        assertEquals(1, actionsRevoked.get(), "action must be revoked on partial enable failure");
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
        assertEquals(16, ui.settings.size(), "the plugin must contribute its Plugin Settings controls");

        plugin.testConnection(ui);

        assertTrue(awaitDialog(ui), "the connection result must reach the runtime dialog");
        assertEquals(BackupPlugin.CONNECTION_DIALOG_ID, ui.dialogs.get(0).id());
        assertEquals(
                "settings.test-result.connected",
                ui.dialogs.get(0).body(),
                "a reachable endpoint reports the connected text");
    }

    @Test
    void inlineConnectionTestActionRunsOnLongTaskLaneAndReportsPlainLanguageErrors() throws Exception {
        final SettingsHost ui = new SettingsHost();
        final FakeContext context = new FakeContext(null, ui);
        final BackupPlugin plugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable();
        applyConfig(context, plugin, savedConfig());

        final dev.turboism.sdk.ui.settings.SettingsControl.Action inlineAction = ui.settings.stream()
                .filter(
                        c -> dev.turboism.plugin.webdavbackup.application.WebDavSettingsContribution
                                .TEST_CONNECTION_CONTROL_ID
                                .equals(c.id()))
                .map(dev.turboism.sdk.ui.settings.SettingsContribution::control)
                .map(dev.turboism.sdk.ui.settings.SettingsControl.Action.class::cast)
                .findFirst()
                .orElseThrow();

        final var okHandle = inlineAction.action().start();
        assertEquals("settings.test-connection.progress", okHandle.progress().message());
        final var okResult = okHandle.completion().toCompletableFuture().get(5, java.util.concurrent.TimeUnit.SECONDS);
        assertTrue(okResult.succeeded());
        assertEquals("settings.test-result.connected", okResult.message());

        forcedStatusCode = 401;
        final var authHandle = inlineAction.action().start();
        final var authResult =
                authHandle.completion().toCompletableFuture().get(5, java.util.concurrent.TimeUnit.SECONDS);
        assertFalse(authResult.succeeded());
        assertEquals("error.auth.unauthorized", authResult.message());
    }

    @Test
    void saveBackupFailureTriggersErrorStatusNotification() throws Exception {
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

        assertTrue(awaitStatus(ui), "a failed save backup must notify the status bar");
        assertEquals("ERROR", ui.statusNotifications.get(0).severity());
        assertEquals(
                BackupPlugin.STATUS_BACKUP_FAILED_ID,
                ui.statusNotifications.get(0).id());
    }

    @Test
    void uploadFailureAndRejectedTasksTriggerStatusNotifications() throws Exception {
        final SettingsHost ui = new SettingsHost();
        final FakeContext context = new FakeContext(null, ui);
        final BackupPlugin plugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable();
        applyConfig(context, plugin, savedConfig());
        assertTrue(context.awaitLog("WEBDAV_TARGET_READY", Duration.ofSeconds(2)));

        forcedStatusCode = 401;
        final java.nio.file.Path artifact = java.nio.file.Files.createTempFile("turboism-backup-fail-", ".cmo3");
        java.nio.file.Files.writeString(artifact, "backup");
        context.backupArtifacts = List.of(TestBackupArtifactHandle.of(artifact));
        plugin.onModelSaved(new dev.turboism.sdk.cubism.ProjectContentSnapshot(
                "model:test",
                "haru_v4.cmo3",
                dev.turboism.sdk.cubism.ProjectContentKind.MODEL,
                java.util.Optional.empty(),
                List.of()));

        assertTrue(awaitStatus(ui), "a failed upload must notify the status bar");
        assertEquals("ERROR", ui.statusNotifications.get(0).severity());
        assertEquals(
                BackupPlugin.STATUS_UPLOAD_FAILED_ID,
                ui.statusNotifications.get(0).id());

        ui.statusNotifications.clear();
        context.rejectTasks = true;
        plugin.testConnection(ui);
        assertTrue(awaitStatus(ui), "a rejected connection test must notify the status bar");
        assertEquals("WARNING", ui.statusNotifications.get(0).severity());
        assertEquals(
                BackupPlugin.STATUS_VERIFY_REJECTED_ID,
                ui.statusNotifications.get(0).id());

        ui.statusNotifications.clear();
        final java.nio.file.Path artifact2 = java.nio.file.Files.createTempFile("turboism-backup-rej-", ".cmo3");
        java.nio.file.Files.writeString(artifact2, "backup");
        context.backupArtifacts = List.of(TestBackupArtifactHandle.of(artifact2));
        plugin.onModelSaved(new dev.turboism.sdk.cubism.ProjectContentSnapshot(
                "model:test",
                "haru_v4.cmo3",
                dev.turboism.sdk.cubism.ProjectContentKind.MODEL,
                java.util.Optional.empty(),
                List.of()));
        assertTrue(awaitStatus(ui), "a rejected upload task must notify the status bar");
        assertEquals("ERROR", ui.statusNotifications.get(0).severity());
        assertEquals(
                BackupPlugin.STATUS_UPLOAD_FAILED_ID,
                ui.statusNotifications.get(0).id());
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
            Thread.sleep(20L);
        }
        return !ui.dialogs.isEmpty();
    }

    private static boolean awaitStatus(final SettingsHost ui) throws InterruptedException {
        final long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (System.nanoTime() < deadline) {
            if (!ui.statusNotifications.isEmpty()) {
                return true;
            }
            Thread.sleep(20L);
        }
        return !ui.statusNotifications.isEmpty();
    }

    /** UI host that accepts settings contributions and records runtime dialogs. */
    private static final class SettingsHost extends dev.turboism.test.ui.RecordingUiHost {
        final List<dev.turboism.sdk.ui.settings.SettingsContribution> settings =
                new java.util.concurrent.CopyOnWriteArrayList<>();
        final List<dev.turboism.sdk.ui.StatusNotification> statusNotifications =
                new java.util.concurrent.CopyOnWriteArrayList<>();

        @Override
        public dev.turboism.sdk.plugin.Registration contributeSettings(
                final dev.turboism.sdk.ui.settings.SettingsContribution contribution) {
            settings.add(contribution);
            return () -> settings.remove(contribution);
        }

        @Override
        public dev.turboism.sdk.plugin.Registration notifyStatus(
                final dev.turboism.sdk.ui.StatusNotification notification) {
            statusNotifications.add(notification);
            return () -> statusNotifications.remove(notification);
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
