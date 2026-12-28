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
 * Headless-safe coverage of the event-driven target rebuild path: enabling
 * before the async registerSchema completes must build the target once
 * {@code binding.init()} finishes without timer retries, {@code disable()} must
 * prevent late callbacks from rebuilding targets or leaving worker threads
 * alive, and concurrent {@code enable()}/{@code completeSchema()} must
 * initialize the target exactly once.
 */
final class BackupPluginTest {

    // Allow bounded headroom for async upload workers under parallel CI load.
    private static final Duration ASYNC_LOG_WAIT = Duration.ofSeconds(10);
    private static final long HISTORY_POLL_INTERVAL_MS = 20L;

    private final List<BackupPlugin> plugins = new ArrayList<>();

    private HttpServer server;
    private int serverPort;
    private volatile java.util.concurrent.CountDownLatch putGate;
    private volatile int mockPutStatus = 201;
    private volatile String mockPropfindXml;
    private volatile byte[] mockGetBody;
    private final List<String> mockRequests = new java.util.concurrent.CopyOnWriteArrayList<>();
    private volatile java.util.function.Function<HttpExchange, Integer> mockRequestHandler;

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
        mockRequests.add(
                exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath());
        final java.util.function.Function<HttpExchange, Integer> custom = mockRequestHandler;
        if (custom != null) {
            final Integer status = custom.apply(exchange);
            if (status != null) {
                exchange.sendResponseHeaders(status, -1);
                exchange.close();
                return;
            }
        }
        switch (exchange.getRequestMethod()) {
            case "MKCOL" -> exchange.sendResponseHeaders(405, -1); // collection exists
            case "PROPFIND" -> {
                final String xml = mockPropfindXml;
                if (xml != null) {
                    final byte[] bytes = xml.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().set("Content-Type", "application/xml; charset=utf-8");
                    exchange.sendResponseHeaders(207, bytes.length);
                    exchange.getResponseBody().write(bytes);
                } else {
                    exchange.sendResponseHeaders(207, -1);
                }
            }
            case "GET" -> {
                final byte[] body = mockGetBody != null ? mockGetBody : new byte[0];
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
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
    void bindingInitCompletionBuildsTargetEventDrivenWithoutRetries() throws Exception {
        FakeContext context = new FakeContext();
        BackupPlugin plugin = new BackupPlugin();
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable(); // registerSchema is still pending: read() yields null
        assertFalse(
                context.hasLog("WEBDAV_TARGET_RETRY"),
                "a not-yet-initialized binding must rely on event-driven init completion, not timer retries");
        assertFalse(
                context.hasLog("WEBDAV_TARGET_READY"),
                "target must stay unavailable until schema registration completes");
        context.registry.completeSchema();
        assertTrue(
                context.awaitLog("WEBDAV_TARGET_READY", Duration.ofSeconds(4)),
                "binding.init() completion must event-drivenly build the target once the schema is registered");
        assertTrue(context.awaitLog("WebDAV backup sync binding initialized", Duration.ofSeconds(1)));
        assertFalse(context.hasLog("WEBDAV_TARGET_RETRY"));
    }

    @Test
    void disablePreventsLateBindingInitFromRebuildingTarget() throws Exception {
        FakeContext context = new FakeContext();
        BackupPlugin plugin = new BackupPlugin();
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable();
        plugin.disable(); // disables binding and drains workers before schema completes
        context.registry.completeSchema();
        awaitWorkerThreadExit();
        assertEquals(0, liveWorkerThreads(), "disable drains all worker threads before returning");
        assertFalse(
                context.hasLog("WEBDAV_TARGET_READY"),
                "a late binding init callback after disable() must never build the target");
        assertFalse(context.hasLog("WEBDAV_TARGET_RETRY"), "no timer retries should ever be scheduled");
    }

    @Test
    void enableAfterInitBuildsTheTargetWithoutRetries() throws Exception {
        FakeContext context = new FakeContext();
        BackupPlugin plugin = new BackupPlugin();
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
    void concurrentEnableAndSchemaCompletionInitializesTargetExactlyOnce() throws Exception {
        final java.util.concurrent.ExecutorService racers = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            for (int iteration = 0; iteration < 25; iteration++) {
                final FakeContext context = new FakeContext();
                final BackupPlugin plugin = new BackupPlugin();
                plugins.add(plugin);
                plugin.init(context);

                final java.util.concurrent.CountDownLatch ready = new java.util.concurrent.CountDownLatch(2);
                final java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
                final java.util.concurrent.Future<?> enableFuture = racers.submit(() -> {
                    ready.countDown();
                    try {
                        start.await();
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                    plugin.enable();
                });
                final java.util.concurrent.Future<?> schemaFuture = racers.submit(() -> {
                    ready.countDown();
                    try {
                        start.await();
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                    context.registry.completeSchema();
                });

                assertTrue(ready.await(2, java.util.concurrent.TimeUnit.SECONDS));
                start.countDown();
                enableFuture.get(5, java.util.concurrent.TimeUnit.SECONDS);
                schemaFuture.get(5, java.util.concurrent.TimeUnit.SECONDS);

                assertTrue(
                        context.awaitLog("WEBDAV_TARGET_READY", Duration.ofSeconds(2)),
                        "iteration " + iteration + ": concurrent enable() and completeSchema() must build target");
                final long readyCount = context.logger.messages().stream()
                        .filter(line -> line.startsWith("WEBDAV_TARGET_READY"))
                        .count();
                assertEquals(
                        1L,
                        readyCount,
                        "iteration " + iteration
                                + ": concurrent enable() and completeSchema() must initialize target exactly once");
                assertTrue(
                        plugin.hasActiveTarget(),
                        "iteration " + iteration
                                + ": target must remain active after concurrent enable() and completeSchema()");
                assertFalse(context.hasLog("WEBDAV_TARGET_RETRY"));
                plugin.shutdown();
                plugins.remove(plugin);
            }
        } finally {
            racers.shutdownNow();
            racers.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS);
        }
    }

    @Test
    void staleNullRefreshCompletionDoesNotWipeNewerTargetOrStallAutoBackupSync() throws Exception {
        final FakeContext context = new FakeContext();
        final java.nio.file.Path backupDir = java.nio.file.Files.createTempDirectory("host-backup-stale-null-");
        context.hostBackupDir = backupDir;
        final BackupPlugin plugin = new BackupPlugin();
        plugins.add(plugin);
        plugin.init(context);

        final dev.turboism.plugin.webdavbackup.webdav.WebDavConfig config = autoConfig();
        context.registry.set(dev.turboism.plugin.webdavbackup.application.WebDavConfigSchema.ENABLED, config.enabled());
        context.registry.set(
                dev.turboism.plugin.webdavbackup.application.WebDavConfigSchema.URL,
                config.url().toString());
        context.registry.set(
                dev.turboism.plugin.webdavbackup.application.WebDavConfigSchema.USERNAME, config.username());
        context.registry.set(
                dev.turboism.plugin.webdavbackup.application.WebDavConfigSchema.PASSWORD, config.password());
        context.registry.set(
                dev.turboism.plugin.webdavbackup.application.WebDavConfigSchema.REMOTE_PATH, config.remotePath());
        context.registry.set(
                dev.turboism.plugin.webdavbackup.application.WebDavConfigSchema.VERIFY_TLS, config.verifyTls());
        context.registry.set(
                dev.turboism.plugin.webdavbackup.application.WebDavConfigSchema.RETRY_MAX, config.retryMax());
        context.registry.set(dev.turboism.plugin.webdavbackup.application.WebDavConfigSchema.RETRY_BASE_DELAY_MS, (int)
                config.retryBaseDelayMs());
        context.registry.set(
                dev.turboism.plugin.webdavbackup.application.WebDavConfigSchema.TIMEOUT_SECONDS,
                config.timeoutSeconds());
        context.registry.set(
                dev.turboism.plugin.webdavbackup.application.WebDavConfigSchema.REMOTE_TRIGGER,
                config.remoteTrigger().name());

        final java.util.concurrent.CountDownLatch staleNullEntered = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch releaseStaleNull = new java.util.concurrent.CountDownLatch(1);
        plugin.refreshCallbackHook = () -> {
            plugin.refreshCallbackHook = null;
            staleNullEntered.countDown();
            try {
                releaseStaleNull.await(5, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        };

        final java.util.concurrent.ExecutorService racer = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            final java.util.concurrent.Future<?> enableFuture = racer.submit(plugin::enable);
            assertTrue(
                    staleNullEntered.await(5, java.util.concurrent.TimeUnit.SECONDS),
                    "enable() refreshTarget() must enter its null completion callback before schema completion");

            // Schema completes while enable()'s stale null callback is paused: target is built and installed.
            context.registry.completeSchema();
            assertTrue(
                    context.awaitLog("WEBDAV_TARGET_READY", Duration.ofSeconds(2)),
                    "schema completion must build the target while the stale null callback is paused");
            assertTrue(
                    context.awaitLog("WEBDAV_TRIGGER_MODE mode=AUTO_BACKUP_SYNC", Duration.ofSeconds(2)),
                    "AUTO_BACKUP_SYNC trigger mode must be activated");
            assertTrue(plugin.hasActiveTarget(), "target must be active before releasing stale null callback");

            // Release the stale null callback from enable() and confirm it neither wipes target nor stalls scans.
            releaseStaleNull.countDown();
            enableFuture.get(5, java.util.concurrent.TimeUnit.SECONDS);

            assertTrue(
                    plugin.hasActiveTarget(),
                    "stale null refreshTarget() completion must not wipe a newer active target");
            assertFalse(
                    context.hasLog("WEBDAV_TARGET_UNAVAILABLE"),
                    "stale null completion must not emit a spurious unavailable warning");

            java.nio.file.Files.writeString(backupDir.resolve("model_backup2026_08_08_120099.cmo3"), "host-artifact");
            context.bus.publish(completedEvent());
            assertTrue(
                    context.awaitLog(
                            "WEBDAV_SYNC_UPLOAD file=model_backup2026_08_08_120099.cmo3", Duration.ofSeconds(3)),
                    "AUTO_BACKUP_SYNC scanOnce() must remain active and upload after stale null completion");
            assertFalse(
                    context.hasLog("WEBDAV_TARGET_LAZY_REBUILT"),
                    "target should never have been wiped or needed lazy rebuild");
        } finally {
            releaseStaleNull.countDown();
            racer.shutdownNow();
            racer.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS);
        }
    }

    @Test
    void initializedBindingLogsTargetUnavailableWhenConfigReadsNull() throws Exception {
        final FakeContext context = new FakeContext();
        final BackupPlugin plugin = new BackupPlugin();
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable();
        assertFalse(
                context.hasLog("WEBDAV_TARGET_UNAVAILABLE"),
                "pending schema registration must stay quiet instead of logging target unavailable");

        context.registry.failReads = true;
        context.registry.completeSchema();
        assertTrue(
                context.awaitLog("WEBDAV_TARGET_UNAVAILABLE reason=invalid-or-unavailable", Duration.ofSeconds(2)),
                "an initialized binding that reads null config must log WEBDAV_TARGET_UNAVAILABLE");
        assertFalse(plugin.hasActiveTarget(), "target must stay null when config is invalid or unavailable");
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
        fireModelSaved(plugin, "model:test", "model.cmo3");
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
        fireModelSaved(plugin, "model:test", "model.cmo3");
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
        fireModelSaved(plugin, "model:test", "model.cmo3");
        assertTrue(
                context.awaitLog("WEBDAV_TARGET_LAZY_REBUILT", ASYNC_LOG_WAIT),
                "a nulled target must be rebuilt lazily from the last saved config");
        assertTrue(context.awaitLog("WEBDAV_SYNC_UPLOAD file=" + artifact.getFileName(), ASYNC_LOG_WAIT));
        assertFalse(context.hasLog("WEBDAV_SYNC_SKIPPED"), "the lazy rebuild must prevent the skip path");
    }

    @Test
    void storedTriggerModeIsLoggedAndAutoModeReactsToBackupCompletedEvent() throws Exception {
        FakeContext context = new FakeContext();
        java.nio.file.Path backupDir = java.nio.file.Files.createTempDirectory("host-backup-event-");
        context.hostBackupDir = backupDir;
        BackupPlugin plugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable();
        applyConfig(context, plugin, autoConfig());
        assertTrue(
                context.awaitLog("WEBDAV_TRIGGER_MODE mode=AUTO_BACKUP_SYNC", Duration.ofSeconds(2)),
                "the trigger mode must be logged");
        java.nio.file.Files.writeString(backupDir.resolve("model_backup2026_08_08_120001.cmo3"), "host-artifact");
        context.bus.publish(completedEvent());
        assertTrue(
                context.awaitLog("WEBDAV_SYNC_UPLOAD file=model_backup2026_08_08_120001.cmo3", Duration.ofSeconds(3)),
                "AUTO_BACKUP_SYNC must upload when BackupCompletedEvent fires");
        assertTrue(
                context.submittedTaskKinds.isEmpty(),
                "AUTO_BACKUP_SYNC must not schedule repeating fixed-delay polling tasks");
    }

    @Test
    void autoBackupWatchServiceUploadsNewFileWithoutManualScan() throws Exception {
        FakeContext context = new FakeContext();
        java.nio.file.Path backupDir = java.nio.file.Files.createTempDirectory("host-backup-watch-");
        context.hostBackupDir = backupDir;
        BackupPlugin plugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable();
        applyConfig(context, plugin, autoConfig());
        // Create a file after WatchService has started without calling scanOnce() or publishing BackupCompletedEvent.
        java.nio.file.Files.writeString(backupDir.resolve("model_backup2026_08_08_120002.cmo3"), "watched-artifact");
        assertTrue(
                context.awaitLog("WEBDAV_SYNC_UPLOAD file=model_backup2026_08_08_120002.cmo3", Duration.ofSeconds(5)),
                "WatchService must detect new backup files and trigger upload");
    }

    @Test
    void autoBackupWatchesNearestAncestorAndPromotesWhenBackupDirCreatedPostStartup() throws Exception {
        FakeContext context = new FakeContext();
        java.nio.file.Path existingParent = java.nio.file.Files.createTempDirectory("host-backup-ancestor-");
        java.nio.file.Path missingBackupDir = existingParent.resolve("cubism").resolve("auto-backup");
        context.hostBackupDir = missingBackupDir;
        BackupPlugin plugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable();
        applyConfig(context, plugin, autoConfig());
        assertTrue(
                context.awaitLog("WEBDAV_TRIGGER_MODE mode=AUTO_BACKUP_SYNC", Duration.ofSeconds(2)),
                "AUTO_BACKUP_SYNC must start even when backupDir does not exist yet");
        assertFalse(
                context.hasLog("WEBDAV_AUTO_WATCH_FAILED"),
                "missing backupDir must watch the nearest existing ancestor instead of failing");

        // Simulate Cubism creating the auto-backup directory after plugin startup and writing a backup.
        java.nio.file.Files.createDirectories(missingBackupDir);
        java.nio.file.Files.writeString(
                missingBackupDir.resolve("model_backup2026_08_08_120004.cmo3"), "post-startup-artifact");

        assertTrue(
                context.awaitLog("WEBDAV_SYNC_UPLOAD file=model_backup2026_08_08_120004.cmo3", Duration.ofSeconds(5)),
                "ancestor watcher must promote to backupDir and upload new backup files created post-startup");
    }

    @Test
    void registerWatchDirectoryClosesWatchServiceWhenRegistrationFails() throws Exception {
        FakeContext context = new FakeContext();
        BackupPlugin plugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
        plugins.add(plugin);
        plugin.init(context);
        final java.util.concurrent.atomic.AtomicBoolean closed = new java.util.concurrent.atomic.AtomicBoolean();
        final java.nio.file.WatchService spyWatchService =
                (java.nio.file.WatchService) java.lang.reflect.Proxy.newProxyInstance(
                        java.nio.file.WatchService.class.getClassLoader(),
                        new Class<?>[] {java.nio.file.WatchService.class},
                        (proxy, method, args) -> {
                            if ("close".equals(method.getName())) {
                                closed.set(true);
                                return null;
                            }
                            throw new UnsupportedOperationException(method.getName());
                        });
        final java.nio.file.FileSystem fakeFs = new java.nio.file.FileSystem() {
            @Override
            public java.nio.file.spi.FileSystemProvider provider() {
                return null;
            }

            @Override
            public void close() {}

            @Override
            public boolean isOpen() {
                return true;
            }

            @Override
            public boolean isReadOnly() {
                return false;
            }

            @Override
            public String getSeparator() {
                return "/";
            }

            @Override
            public Iterable<java.nio.file.Path> getRootDirectories() {
                return List.of();
            }

            @Override
            public Iterable<java.nio.file.FileStore> getFileStores() {
                return List.of();
            }

            @Override
            public java.util.Set<String> supportedFileAttributeViews() {
                return java.util.Set.of();
            }

            @Override
            public java.nio.file.Path getPath(final String first, final String... more) {
                throw new UnsupportedOperationException();
            }

            @Override
            public java.nio.file.PathMatcher getPathMatcher(final String syntaxAndPattern) {
                throw new UnsupportedOperationException();
            }

            @Override
            public java.nio.file.attribute.UserPrincipalLookupService getUserPrincipalLookupService() {
                throw new UnsupportedOperationException();
            }

            @Override
            public java.nio.file.WatchService newWatchService() {
                return spyWatchService;
            }
        };
        final java.nio.file.Path failingPath = (java.nio.file.Path) java.lang.reflect.Proxy.newProxyInstance(
                java.nio.file.Path.class.getClassLoader(),
                new Class<?>[] {java.nio.file.Path.class},
                (proxy, method, args) -> {
                    if ("getFileSystem".equals(method.getName())) {
                        return fakeFs;
                    }
                    if ("register".equals(method.getName())) {
                        throw new java.nio.file.NoSuchFileException("/missing/auto-backup");
                    }
                    throw new UnsupportedOperationException(method.getName());
                });

        final BackupPlugin.WatchRegistration registration = plugin.registerWatchDirectory(failingPath);

        assertEquals(null, registration);
        assertTrue(closed.get(), "WatchService must be closed when directory registration throws IOException");
        assertTrue(
                context.hasLog("WEBDAV_AUTO_WATCH_FAILED NoSuchFileException"),
                "registration failure must still log a warning");
    }

    @Test
    void autoBackupStartupReconciliationUploadsPreExistingFile() throws Exception {
        FakeContext context = new FakeContext();
        java.nio.file.Path backupDir = java.nio.file.Files.createTempDirectory("host-backup-startup-");
        java.nio.file.Files.writeString(backupDir.resolve("model_backup2026_08_08_120003.cmo3"), "preexisting");
        context.hostBackupDir = backupDir;
        BackupPlugin plugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable();
        applyConfig(context, plugin, autoConfig());
        assertTrue(
                context.awaitLog("WEBDAV_SYNC_UPLOAD file=model_backup2026_08_08_120003.cmo3", Duration.ofSeconds(5)),
                "startup reconciliation pass must upload pre-existing backup files");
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
    void repeatedRefreshTargetWithUnchangedConfigDoesNotRebuildTarget() throws Exception {
        final FakeContext context = new FakeContext();
        final BackupPlugin plugin = new BackupPlugin();
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable();
        assertFalse(context.hasLog("WEBDAV_TARGET_RETRY"));

        applyConfig(context, plugin, autoConfig());
        assertTrue(context.awaitLog("WEBDAV_TARGET_READY url=http://127.0.0.1:" + serverPort, Duration.ofSeconds(2)));
        final long readyCountBeforeRepeat = context.logger.messages().stream()
                .filter(line -> line.startsWith("WEBDAV_TARGET_READY"))
                .count();

        plugin.refreshTarget();

        final long readyCountAfterRepeat = context.logger.messages().stream()
                .filter(line -> line.startsWith("WEBDAV_TARGET_READY"))
                .count();
        assertEquals(
                readyCountBeforeRepeat,
                readyCountAfterRepeat,
                "repeating refreshTarget for an unchanged config must not rebuild the target");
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
        fireModelSaved(plugin, "model:test", "model.cmo3");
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
        fireModelSaved(plugin, "model:test", "model.cmo3");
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
            fireModelSaved(plugin, "model:test", "model.cmo3");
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
        fireModelSaved(plugin, "model:test", "model.cmo3");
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

        fireModelSaved(plugin, "model:test", "haru_v4.cmo3");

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
        fireModelSaved(plugin, "model:test", "model.cmo3");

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
    void parallelBatchUploadsDoNotHeadOfLineBlockAndCleanTempFilesOnlyAfterBatchCompletes() throws Exception {
        final FakeContext context = new FakeContext();
        final BackupPlugin plugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable();
        final var fastConfig = new dev.turboism.plugin.webdavbackup.webdav.WebDavConfig(
                true,
                java.net.URI.create("http://127.0.0.1:" + serverPort),
                "alice",
                "pw",
                "/backup",
                true,
                2,
                20L,
                30);
        applyConfig(context, plugin, fastConfig);
        assertTrue(context.awaitLog("WEBDAV_TARGET_READY", Duration.ofSeconds(2)));

        final java.nio.file.Path tempDir = java.nio.file.Files.createTempDirectory("turboism-backup-parallel-");
        final List<java.nio.file.Path> files = new ArrayList<>();
        final List<dev.turboism.sdk.cubism.backup.BackupArtifactHandle> handles = new ArrayList<>();
        for (String name : List.of(
                "01_slow.cmo3", "02_retry500.cmo3", "03_fast.cmo3", "04_fast.cmo3", "05_fast.cmo3", "06_fast.cmo3")) {
            final java.nio.file.Path file = tempDir.resolve(name);
            java.nio.file.Files.writeString(file, "payload-" + name);
            files.add(file);
            handles.add(TestBackupArtifactHandle.of(file));
        }
        context.backupArtifacts = handles;

        final java.util.concurrent.CountDownLatch fastCompletedWhileSlowBlocked =
                new java.util.concurrent.CountDownLatch(2);
        final java.util.concurrent.CountDownLatch slowInFlight = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.atomic.AtomicBoolean slowTempExistedAfterFastFinished =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        final java.util.concurrent.atomic.AtomicInteger retryAttempts = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger inFlightPuts = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger maxConcurrentPuts =
                new java.util.concurrent.atomic.AtomicInteger();

        mockRequestHandler = exchange -> {
            if (!"PUT".equals(exchange.getRequestMethod())) {
                return null;
            }
            final int active = inFlightPuts.incrementAndGet();
            maxConcurrentPuts.accumulateAndGet(active, Math::max);
            try {
                final String path = exchange.getRequestURI().getPath();
                if (path.endsWith("/01_slow.cmo3")) {
                    slowInFlight.countDown();
                    // Wait until at least 2 independent artifacts finish uploading in parallel.
                    assertTrue(
                            fastCompletedWhileSlowBlocked.await(5, java.util.concurrent.TimeUnit.SECONDS),
                            "independent artifacts must upload while a slow artifact is blocked");
                    slowTempExistedAfterFastFinished.set(java.nio.file.Files.exists(files.get(0)));
                    return 201;
                }
                if (path.endsWith("/02_retry500.cmo3")) {
                    return retryAttempts.incrementAndGet() == 1 ? 500 : 201;
                }
                // Wait briefly for slow upload to enter flight so concurrency is observable.
                slowInFlight.await(2, java.util.concurrent.TimeUnit.SECONDS);
                fastCompletedWhileSlowBlocked.countDown();
                return 201;
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return 500;
            } finally {
                inFlightPuts.decrementAndGet();
            }
        };

        try {
            fireModelSaved(plugin, "model:test", "model.cmo3");

            assertTrue(
                    context.awaitLog("WEBDAV_SYNC_COMPLETED files=6", ASYNC_LOG_WAIT),
                    "all 6 artifacts in the batch must complete");
            assertTrue(
                    maxConcurrentPuts.get() >= 2 && maxConcurrentPuts.get() <= BackupPlugin.MAX_CONCURRENT_UPLOADS,
                    "batch uploads must run with bounded concurrency, observed peak=" + maxConcurrentPuts.get());
            assertTrue(
                    slowTempExistedAfterFastFinished.get(),
                    "cleanupTempArtifacts must not run before all batch tasks complete");
            assertEquals(2, retryAttempts.get(), "transient 500 artifact must retry and succeed");
            assertEquals(
                    1L,
                    mockRequests.stream().filter(r -> r.startsWith("MKCOL ")).count(),
                    "batch must send at most 1 MKCOL");
            assertEquals(
                    1L,
                    mockRequests.stream().filter(r -> r.startsWith("PROPFIND ")).count(),
                    "batch must send at most 1 PROPFIND");

            // Wait for finally-block temp cleanup after completion log.
            assertTrue(context.awaitLog("WEBDAV_TEMP_CLEANUP file=06_fast.cmo3", Duration.ofSeconds(2)));
            for (java.nio.file.Path file : files) {
                assertFalse(java.nio.file.Files.exists(file), "temp file must be discarded after batch completes");
            }
            assertEquals(6, plugin.syncHistory().snapshot().size(), "each artifact must record its own history entry");
            assertTrue(plugin.syncHistory().snapshot().stream()
                    .allMatch(event -> event.status()
                            == dev.turboism.plugin.webdavbackup.application.WebDavSyncEvent.Status.SUCCESS));
        } finally {
            mockRequestHandler = null;
        }
    }

    @Test
    void parallelAutoBackupScanRollsBackOnlyFailedArtifacts() throws Exception {
        final FakeContext context = new FakeContext();
        final BackupPlugin plugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable();
        final java.nio.file.Path backupDir = java.nio.file.Files.createTempDirectory("host-backup-partial-");
        context.hostBackupDir = backupDir;
        for (int i = 1; i <= 4; i++) {
            java.nio.file.Files.writeString(
                    backupDir.resolve("model_backup2026_08_08_12000" + i + ".cmo3"), "host-artifact-" + i);
        }
        final java.util.concurrent.atomic.AtomicBoolean failSecond =
                new java.util.concurrent.atomic.AtomicBoolean(true);
        mockRequestHandler = exchange -> {
            if ("PUT".equals(exchange.getRequestMethod())
                    && exchange.getRequestURI().getPath().endsWith("120002.cmo3")
                    && failSecond.get()) {
                return 401;
            }
            return null;
        };
        final java.util.concurrent.CountDownLatch initialOutcomes = new java.util.concurrent.CountDownLatch(4);
        final var outcomeRegistration = plugin.syncHistory().addListener(initialOutcomes::countDown);
        try {
            applyConfig(context, plugin, autoConfig());
            assertTrue(context.awaitLog("WEBDAV_TARGET_READY", Duration.ofSeconds(2)));
            plugin.scanOnce();
            assertTrue(
                    initialOutcomes.await(5, java.util.concurrent.TimeUnit.SECONDS),
                    "all 4 artifacts must record an outcome");

            final var snapshot = plugin.syncHistory().snapshot();
            assertEquals(4, snapshot.size(), "all 4 artifacts must record an outcome");
            assertEquals(
                    3L,
                    snapshot.stream()
                            .filter(e -> e.status()
                                    == dev.turboism.plugin.webdavbackup.application.WebDavSyncEvent.Status.SUCCESS)
                            .count());
            assertEquals(
                    1L,
                    snapshot.stream()
                            .filter(e -> e.status()
                                    == dev.turboism.plugin.webdavbackup.application.WebDavSyncEvent.Status.FAILED)
                            .count());

            // Recover server and re-scan: only the failed artifact should be retried.
            final java.util.concurrent.CountDownLatch retryOutcome = new java.util.concurrent.CountDownLatch(1);
            final var retryRegistration = plugin.syncHistory().addListener(retryOutcome::countDown);
            try {
                failSecond.set(false);
                mockRequests.clear();
                plugin.scanOnce();
                assertTrue(
                        retryOutcome.await(5, java.util.concurrent.TimeUnit.SECONDS),
                        "rolled-back artifact must record a retry outcome");
            } finally {
                retryRegistration.close();
            }

            final List<String> retryPuts =
                    mockRequests.stream().filter(r -> r.startsWith("PUT ")).toList();
            assertEquals(
                    List.of("PUT /backup/model_backup2026_08_08_120002.cmo3"),
                    retryPuts,
                    "only the rolled-back failed artifact should be uploaded on rescan");
            assertEquals(
                    0L,
                    mockRequests.stream().filter(r -> r.startsWith("MKCOL ")).count(),
                    "rescan must reuse cached collection");
        } finally {
            outcomeRegistration.close();
            mockRequestHandler = null;
        }
    }

    @Test
    void disableInterruptsActiveBatchUploadsJoinsWorkersWithinBoundAndDiscardsPendingTempArtifacts() throws Exception {
        final FakeContext context = new FakeContext();
        final BackupPlugin plugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable();
        applyConfig(context, plugin, savedConfig());
        assertTrue(context.awaitLog("WEBDAV_TARGET_READY", Duration.ofSeconds(2)));

        final java.nio.file.Path tempDir = java.nio.file.Files.createTempDirectory("turboism-backup-disable-batch-");
        final List<java.nio.file.Path> files = new ArrayList<>();
        final List<dev.turboism.sdk.cubism.backup.BackupArtifactHandle> handles = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            final java.nio.file.Path file = tempDir.resolve("batch_disable_" + i + ".cmo3");
            java.nio.file.Files.writeString(file, "temp-content-" + i);
            files.add(file);
            handles.add(TestBackupArtifactHandle.of(file));
        }
        context.backupArtifacts = handles;
        putGate = new java.util.concurrent.CountDownLatch(1);
        try {
            fireModelSaved(plugin, "model:test", "model.cmo3");
            assertTrue(
                    context.awaitLog("WEBDAV_SYNC_UPLOAD file=", Duration.ofSeconds(2)),
                    "batch uploads must be active before disable()");

            final long startNanos = System.nanoTime();
            plugin.disable();
            final long elapsedMillis =
                    java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
            plugins.remove(plugin);

            assertTrue(
                    elapsedMillis <= BackupPlugin.WORKER_SHUTDOWN_BOUND_MILLIS,
                    "disable() must interrupt and join workers within WORKER_SHUTDOWN_BOUND_MILLIS, took "
                            + elapsedMillis + "ms");
            awaitWorkerThreadExit();
            assertEquals(0, liveWorkerThreads(), "all plugin worker threads must terminate after disable()");
            for (java.nio.file.Path file : files) {
                assertFalse(
                        java.nio.file.Files.exists(file),
                        "disable() must discard every pending temporary artifact: " + file.getFileName());
            }
        } finally {
            putGate.countDown();
            putGate = null;
        }
    }

    @Test
    void cachedParallelBatchUploadReducesRequestsAndWallClockTimeAgainstSimulatedLatency() throws Exception {
        final int artifactCount = 20;
        final long simulatedRttMs = 25L;
        final java.nio.file.Path backupDir = java.nio.file.Files.createTempDirectory("host-backup-bench-");
        final List<dev.turboism.sdk.cubism.backup.BackupArtifactHandle> handles = new ArrayList<>();
        for (int i = 0; i < artifactCount; i++) {
            final java.nio.file.Path file = backupDir.resolve(String.format("bench_backup2026_08_08_1200%02d.cmo3", i));
            java.nio.file.Files.writeString(file, "benchmark-payload-" + i);
            handles.add(TestBackupArtifactHandle.of(file));
        }

        mockRequestHandler = exchange -> {
            try {
                Thread.sleep(simulatedRttMs);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            return null;
        };

        try {
            // Before baseline: sequential uncached uploads (3N requests: MKCOL + PROPFIND + PUT per artifact).
            mockRequests.clear();
            final var benchConfig = new dev.turboism.plugin.webdavbackup.webdav.WebDavConfig(
                    true,
                    java.net.URI.create("http://127.0.0.1:" + serverPort),
                    "alice",
                    "pw",
                    "/backup",
                    true,
                    0,
                    0L,
                    30,
                    dev.turboism.plugin.webdavbackup.webdav.WebDavConfig.RemoteTrigger.AUTO_BACKUP_SYNC);
            final long seqStart = System.nanoTime();
            for (dev.turboism.sdk.cubism.backup.BackupArtifactHandle handle : handles) {
                try (var uncachedTarget = new dev.turboism.plugin.webdavbackup.webdav.WebDavSyncTarget(benchConfig)) {
                    uncachedTarget.sync(List.of(handle));
                }
            }
            final long seqElapsedMs = java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - seqStart);
            final int seqRequests = mockRequests.size();

            // After: cached collection + bounded parallel batch upload via BackupPlugin.scanOnce().
            mockRequests.clear();
            final FakeContext context = new FakeContext();
            context.hostBackupDir = backupDir;
            final BackupPlugin plugin =
                    new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
            plugins.add(plugin);
            plugin.init(context);
            plugin.enable();
            // Seed config and build target without starting background scanner race by using SAVE_TRIGGERED,
            // then invoke scanOnce() directly for a deterministic measurement.
            final var savedBenchConfig = new dev.turboism.plugin.webdavbackup.webdav.WebDavConfig(
                    true,
                    java.net.URI.create("http://127.0.0.1:" + serverPort),
                    "alice",
                    "pw",
                    "/backup",
                    true,
                    0,
                    0L,
                    30,
                    dev.turboism.plugin.webdavbackup.webdav.WebDavConfig.RemoteTrigger.SAVE_TRIGGERED);
            applyConfig(context, plugin, savedBenchConfig);
            assertTrue(context.awaitLog("WEBDAV_TARGET_READY", Duration.ofSeconds(2)));

            final long parStart = System.nanoTime();
            plugin.scanOnce();
            final long parElapsedMs = java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - parStart);
            final int parRequests = mockRequests.size();
            final long parMkcol =
                    mockRequests.stream().filter(r -> r.startsWith("MKCOL ")).count();
            final long parPropfind =
                    mockRequests.stream().filter(r -> r.startsWith("PROPFIND ")).count();
            final long parPuts =
                    mockRequests.stream().filter(r -> r.startsWith("PUT ")).count();

            assertEquals(artifactCount * 3, seqRequests, "uncached sequential baseline sends 3N requests");
            assertEquals(1L, parMkcol, "cached parallel batch sends at most 1 MKCOL");
            assertEquals(1L, parPropfind, "cached parallel batch sends at most 1 PROPFIND");
            assertEquals(artifactCount, parPuts, "cached parallel batch sends N PUT requests");
            assertTrue(
                    parRequests < seqRequests,
                    "cached batch must send fewer HTTP requests (" + parRequests + " vs " + seqRequests + ")");
            assertTrue(
                    parElapsedMs < seqElapsedMs,
                    "cached parallel batch must finish faster than sequential baseline (" + parElapsedMs + "ms vs "
                            + seqElapsedMs + "ms)");

            // Second batch of 5 new artifacts must send 0 metadata requests.
            mockRequests.clear();
            for (int i = 0; i < 5; i++) {
                java.nio.file.Files.writeString(
                        backupDir.resolve(String.format("bench2_backup2026_08_08_1201%02d.cmo3", i)),
                        "benchmark2-payload-" + i);
            }
            plugin.scanOnce();
            assertEquals(
                    0L,
                    mockRequests.stream().filter(r -> r.startsWith("MKCOL ")).count(),
                    "second batch must send 0 MKCOL requests");
            assertEquals(
                    0L,
                    mockRequests.stream().filter(r -> r.startsWith("PROPFIND ")).count(),
                    "second batch must send 0 PROPFIND requests");
            assertEquals(
                    5L,
                    mockRequests.stream().filter(r -> r.startsWith("PUT ")).count(),
                    "second batch must send 5 PUT requests");
        } finally {
            mockRequestHandler = null;
        }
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

    @Test
    void listAndRestoreRemoteBackupsRunOnLongRunningLaneSaveNonDestructiveCopyAndOpenDirectory() throws Exception {
        final SettingsHost ui = new SettingsHost();
        final FakeContext context = new FakeContext(null, ui);
        context.pluginDataDir = java.nio.file.Files.createTempDirectory("webdav-plugin-data-");
        final BackupPlugin plugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable();
        applyConfig(context, plugin, savedConfig());

        final byte[] payload = "restored-model-payload".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        mockGetBody = payload;
        mockPropfindXml = """
                <?xml version="1.0" encoding="utf-8"?>
                <D:multistatus xmlns:D="DAV:">
                  <D:response>
                    <D:href>/backup/</D:href>
                    <D:propstat>
                      <D:prop><D:resourcetype><D:collection/></D:resourcetype></D:prop>
                      <D:status>HTTP/1.1 200 OK</D:status>
                    </D:propstat>
                  </D:response>
                  <D:response>
                    <D:href>/backup/miku_rig_02.cmo3</D:href>
                    <D:propstat>
                      <D:prop>
                        <D:getcontentlength>%d</D:getcontentlength>
                        <D:getlastmodified>Sun, 09 Aug 2026 12:30:00 GMT</D:getlastmodified>
                      </D:prop>
                      <D:status>HTTP/1.1 200 OK</D:status>
                    </D:propstat>
                  </D:response>
                </D:multistatus>
                """.formatted(payload.length);

        final CompletableFuture<dev.turboism.plugin.webdavbackup.ui.WebDavBackupWindow.RemoteListResult> listFuture =
                new CompletableFuture<>();
        plugin.listRemoteBackups(savedConfig(), listFuture::complete);
        final var listResult = listFuture.get(5, java.util.concurrent.TimeUnit.SECONDS);

        assertTrue(listResult.success(), "listRemoteBackups must succeed");
        assertEquals(1, listResult.entries().size());
        assertEquals("miku_rig_02.cmo3", listResult.entries().get(0).fileName());

        // Pre-create an existing file with the same name to verify non-destructive placement.
        final java.nio.file.Path restoredDir = context.paths().dataDir().resolve("restored");
        java.nio.file.Files.createDirectories(restoredDir);
        java.nio.file.Files.writeString(restoredDir.resolve("miku_rig_02.cmo3"), "existing-do-not-overwrite");

        final CompletableFuture<dev.turboism.plugin.webdavbackup.ui.WebDavBackupWindow.RestoreResult> restoreFuture =
                new CompletableFuture<>();
        plugin.restoreRemoteBackup(savedConfig(), listResult.entries().get(0), restoreFuture::complete);
        final var restoreResult = restoreFuture.get(5, java.util.concurrent.TimeUnit.SECONDS);

        assertTrue(restoreResult.success(), "restoreRemoteBackup must succeed: " + restoreResult.message());
        assertEquals("miku_rig_02-copy-1.cmo3", restoreResult.savedFileName());
        assertEquals(restoredDir.toAbsolutePath().normalize().toString(), restoreResult.savedDirectory());
        assertTrue(
                restoreResult.message().contains("miku_rig_02-copy-1.cmo3"),
                "restore message must contain saved filename: " + restoreResult.message());
        assertTrue(
                restoreResult
                        .message()
                        .contains(restoredDir.toAbsolutePath().normalize().toString()),
                "restore message must contain saved directory path: " + restoreResult.message());
        assertEquals(
                "existing-do-not-overwrite",
                java.nio.file.Files.readString(restoredDir.resolve("miku_rig_02.cmo3")),
                "existing local file must never be overwritten");
        assertEquals(
                "restored-model-payload",
                java.nio.file.Files.readString(restoredDir.resolve("miku_rig_02-copy-1.cmo3")));
        assertEquals(
                List.of(
                        dev.turboism.sdk.task.PluginTaskKind.LONG_RUNNING,
                        dev.turboism.sdk.task.PluginTaskKind.LONG_RUNNING),
                context.submittedTaskKinds,
                "remote list and restore must both run on PluginTaskKind.LONG_RUNNING");
        assertEquals(
                List.of(new dev.turboism.sdk.storage.StoragePath(
                        dev.turboism.sdk.storage.StorageRoot.DATA, "restored")),
                ui.openedDirectories,
                "restoreRemoteBackup must open the restored directory via UiHostCapabilityService.openDirectory");
    }

    @Test
    void openRestoredDirectoryInvokesHostCapabilityAndFallsBackWithPathWhenUnavailable() throws Exception {
        final SettingsHost ui = new SettingsHost();
        final FakeContext context = new FakeContext(null, ui);
        context.pluginDataDir = java.nio.file.Files.createTempDirectory("webdav-open-dir-");
        final BackupPlugin plugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable();

        final java.nio.file.Path restoredDir = context.paths().dataDir().resolve("restored");
        final String expectedPath = restoredDir.toAbsolutePath().normalize().toString();

        final var okResult = plugin.openRestoredDirectory();
        assertTrue(okResult.success(), "openRestoredDirectory should succeed when host supports openDirectory");
        assertEquals(expectedPath, okResult.directoryPath());
        assertTrue(java.nio.file.Files.isDirectory(restoredDir), "restored directory should be created if missing");
        assertEquals(
                List.of(new dev.turboism.sdk.storage.StoragePath(
                        dev.turboism.sdk.storage.StorageRoot.DATA, "restored")),
                ui.openedDirectories);

        // Now verify unavailable host falls back with localized path guidance.
        final dev.turboism.test.ui.RecordingUiHost failingUi = new dev.turboism.test.ui.RecordingUiHost() {
            @Override
            public dev.turboism.sdk.plugin.Registration contributeSettings(
                    final dev.turboism.sdk.ui.settings.SettingsContribution contribution) {
                return () -> {};
            }

            @Override
            public void openDirectory(final dev.turboism.sdk.storage.StoragePath directory) {
                throw new UnsupportedOperationException("no desktop environment");
            }
        };
        final FakeContext failingContext = new FakeContext(null, failingUi);
        failingContext.pluginDataDir = java.nio.file.Files.createTempDirectory("webdav-open-dir-fail-");
        final BackupPlugin failingPlugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
        plugins.add(failingPlugin);
        failingPlugin.init(failingContext);
        failingPlugin.enable();

        final String failingExpectedPath = failingContext
                .paths()
                .dataDir()
                .resolve("restored")
                .toAbsolutePath()
                .normalize()
                .toString();
        final var failResult = failingPlugin.openRestoredDirectory();
        assertFalse(failResult.success(), "openRestoredDirectory must report failure when host throws");
        assertEquals(failingExpectedPath, failResult.directoryPath());
        assertTrue(
                failResult.message().contains(failingExpectedPath),
                "fallback message must include directory path: " + failResult.message());
    }

    /** Live threads owned by plugin worker executors. */
    private static List<Thread> workerThreads() {
        final List<Thread> threads = new ArrayList<>();
        for (final Thread thread : Thread.getAllStackTraces().keySet()) {
            final String name = thread.getName();
            if (thread.isAlive()
                    && (name.startsWith("webdav-upload-reader-")
                            || name.startsWith("webdav-upload-dispatch-")
                            || name.startsWith("turboism-webdav-tasks-"))) {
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

    @Test
    void animationSaveLifecycleEventTriggersSaveBackupUpload() throws Exception {
        final FakeContext context = new FakeContext();
        final BackupPlugin plugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable();
        applyConfig(context, plugin, savedConfig());
        assertTrue(context.awaitLog("WEBDAV_TARGET_READY", Duration.ofSeconds(2)));

        final java.nio.file.Path artifact = java.nio.file.Files.createTempFile("turboism-anim-backup-test-", ".can3");
        java.nio.file.Files.writeString(artifact, "animation-backup");
        context.backupArtifacts = List.of(TestBackupArtifactHandle.of(artifact));
        fireProjectFileLifecycleOn(
                plugin,
                dev.turboism.sdk.cubism.ProjectContentKind.ANIMATION,
                dev.turboism.sdk.cubism.ProjectFileOperationType.SAVE,
                "anim:test",
                "scene.can3");

        assertTrue(
                context.awaitLog("WEBDAV_SYNC_UPLOAD file=" + artifact.getFileName(), Duration.ofSeconds(2)),
                "animation SAVE lifecycle event must trigger save-triggered backup upload");
    }

    @Test
    void nonSaveAndNonOnProjectFileLifecycleEventsAreIgnored() throws Exception {
        final FakeContext context = new FakeContext();
        context.backupAfterSave = CompletableFuture.failedFuture(new IllegalStateException("must not be called"));
        final BackupPlugin plugin =
                new BackupPlugin(new BackupPlugin.RetryPolicy(List.of(Duration.ofMillis(50), Duration.ofHours(1))));
        plugins.add(plugin);
        plugin.init(context);
        plugin.enable();
        applyConfig(context, plugin, savedConfig());
        assertTrue(context.awaitLog("WEBDAV_TARGET_READY", Duration.ofSeconds(2)));

        for (dev.turboism.sdk.cubism.ProjectContentKind kind : List.of(
                dev.turboism.sdk.cubism.ProjectContentKind.MODEL,
                dev.turboism.sdk.cubism.ProjectContentKind.ANIMATION)) {
            for (dev.turboism.sdk.cubism.ProjectFileOperationType op : List.of(
                    dev.turboism.sdk.cubism.ProjectFileOperationType.CREATE,
                    dev.turboism.sdk.cubism.ProjectFileOperationType.OPEN,
                    dev.turboism.sdk.cubism.ProjectFileOperationType.CLOSE)) {
                fireProjectFileLifecycleOn(plugin, kind, op, "doc:test", "doc.cmo3");
            }
        }

        final dev.turboism.sdk.cubism.ProjectFileOperation saveOp = new dev.turboism.sdk.cubism.ProjectFileOperation(
                dev.turboism.sdk.cubism.ProjectContentKind.MODEL,
                dev.turboism.sdk.cubism.ProjectFileOperationType.SAVE,
                java.util.Optional.of("model:test"),
                "model.cmo3",
                java.util.Optional.of("model.cmo3"));
        final dev.turboism.sdk.cubism.ProjectContentSnapshot snapshot =
                new dev.turboism.sdk.cubism.ProjectContentSnapshot(
                        "model:test",
                        "model.cmo3",
                        dev.turboism.sdk.cubism.ProjectContentKind.MODEL,
                        java.util.Optional.empty(),
                        List.of());
        plugin.onProjectFileLifecycle(new dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.Before(saveOp));
        plugin.onProjectFileLifecycle(new dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.After(
                dev.turboism.sdk.cubism.ProjectFileOperationResult.succeeded(saveOp, snapshot)));

        assertFalse(context.hasLog("SAVE_BACKUP_FAILED"), "non-SAVE and non-On events must not trigger backup");
        assertFalse(context.hasLog("BACKUP_AFTER_SAVE_OK"), "non-SAVE and non-On events must not trigger backup");
        assertFalse(context.hasLog("WEBDAV_SYNC_UPLOAD"), "non-SAVE and non-On events must not trigger upload");
    }

    private static void fireModelSaved(final BackupPlugin plugin, final String contentId, final String name) {
        fireProjectFileLifecycleOn(
                plugin,
                dev.turboism.sdk.cubism.ProjectContentKind.MODEL,
                dev.turboism.sdk.cubism.ProjectFileOperationType.SAVE,
                contentId,
                name);
    }

    private static void fireProjectFileLifecycleOn(
            final BackupPlugin plugin,
            final dev.turboism.sdk.cubism.ProjectContentKind kind,
            final dev.turboism.sdk.cubism.ProjectFileOperationType operationType,
            final String contentId,
            final String name) {
        final dev.turboism.sdk.cubism.ProjectContentSnapshot snapshot =
                new dev.turboism.sdk.cubism.ProjectContentSnapshot(
                        contentId, name, kind, java.util.Optional.empty(), List.of());
        final dev.turboism.sdk.cubism.ProjectFileOperation operation = new dev.turboism.sdk.cubism.ProjectFileOperation(
                kind, operationType, java.util.Optional.of(contentId), name, java.util.Optional.of(name));
        plugin.onProjectFileLifecycle(
                new dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.On(operation, snapshot));
    }

    private static dev.turboism.sdk.cubism.backup.BackupCompletedEvent completedEvent() {
        return new dev.turboism.sdk.cubism.backup.BackupCompletedEvent(
                1_000L,
                List.of(new dev.turboism.sdk.cubism.backup.BackupArtifact("model_backup.cmo3", 128L, false)),
                List.of(new dev.turboism.sdk.cubism.backup.BackupDocumentStatus("model.cmo3", 1_000L, 900L, false)));
    }

    /** Recording plugin context with a gated config registry. */
}
