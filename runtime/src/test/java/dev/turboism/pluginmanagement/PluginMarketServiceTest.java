package dev.turboism.pluginmanagement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.internal.core.CorePluginManagement.PluginInfo;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogArtifact;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogLocalization;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogPermission;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogPlugin;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogRelease;
import dev.turboism.pluginmanagement.PluginCatalogClient.DownloadControl;
import dev.turboism.pluginmanagement.PluginMarketService.PluginMarketStatus;
import dev.turboism.pluginmanagement.PluginMarketService.StatusType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PluginMarketServiceTest {

    @TempDir
    Path home;

    private static void installPluginJar(final Path home, final String pluginId, final String version)
            throws Exception {
        final Path pluginsDir = home.resolve("plugins");
        Files.createDirectories(pluginsDir);
        final byte[] jar = PluginManagementPackageFixture.pluginJarBytes(pluginId, version);
        Files.write(pluginsDir.resolve(pluginId + ".jar"), jar);
    }

    private static PluginMetricsClient offlineMetricsClient() {
        final java.net.URI endpoint = java.net.URI.create("https://metrics.invalid/api/v2/metrics");
        return new PluginMetricsClient(endpoint, endpoint, endpoint, uri -> {
            throw new java.io.IOException("metrics offline in test");
        });
    }

    @Test
    void repeatedMarketDownloadStagesOneValidPackageThatAppliesAfterRestart() throws Exception {
        final byte[] jar = PluginManagementPackageFixture.pluginJarBytes("dev.market", "1.0.0");
        final Path source = java.nio.file.Files.write(home.resolve("source.jar"), jar);
        final var prepared = (dev.turboism.distribution.LocalPluginJarPreparer.Prepared)
                new dev.turboism.distribution.LocalPluginJarPreparer().prepare(source, home.resolve("fixture"));
        final var artifact = new CatalogArtifact(
                "application/java-archive",
                "test.jar",
                "https://github.com/turboism/test/releases/download/v1/test.jar",
                prepared.value().jarSha256(),
                prepared.value().descriptorSha256(),
                jar.length);
        final var release = new CatalogRelease(
                "1.0.0",
                "stable",
                "active",
                Instant.now(),
                "workflow",
                List.of(),
                "[0.67.0,1.0.0)",
                false,
                List.of(),
                List.of("windows-x64"),
                List.of(),
                List.of(),
                "https://github.com/turboism/test/releases/tag/v1",
                Optional.empty(),
                artifact,
                false);
        final var plugin = new CatalogPlugin(
                "dev.market",
                "market",
                "Market",
                "",
                "official",
                "Test",
                "MIT",
                "https://github.com/turboism/test",
                "https://github.com/turboism/test/issues",
                Map.of(),
                List.of(release));
        final PluginCatalogClient client = new PluginCatalogClient(
                PluginCatalogClient.CATALOG_URI,
                PluginCatalogClient.SIGNATURE_URI,
                java.time.Duration.ofSeconds(5),
                uri -> new java.net.HttpURLConnection(uri.toURL()) {
                    public void connect() {}

                    public void disconnect() {}

                    public boolean usingProxy() {
                        return false;
                    }

                    public int getResponseCode() {
                        return 200;
                    }

                    public long getContentLengthLong() {
                        return jar.length;
                    }

                    public java.io.InputStream getInputStream() {
                        return new java.io.ByteArrayInputStream(jar);
                    }
                });
        final PendingPluginOperations pending = new PendingPluginOperations(home);
        final CountDownLatch metricsReported = new CountDownLatch(2);
        final AtomicInteger metricsReports = new AtomicInteger();
        final java.net.URI metricsEndpoint = java.net.URI.create("https://metrics.invalid/api/v2/metrics");
        final PluginMetricsClient metricsClient =
                new PluginMetricsClient(metricsEndpoint, metricsEndpoint, metricsEndpoint, uri -> {
                    metricsReports.incrementAndGet();
                    metricsReported.countDown();
                    throw new java.io.IOException("metrics offline");
                });
        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, List::of);
                var market = new PluginMarketService(
                        home,
                        client,
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        pending,
                        mgmt,
                        Optional::empty,
                        dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                        ignored -> {},
                        metricsClient)) {
            for (int i = 0; i < 2; i++) {
                final var result = market.installOrUpdate(plugin, release)
                        .toCompletableFuture()
                        .get(5, TimeUnit.SECONDS);
                assertTrue(result.accepted(), result.toString());
            }
            assertEquals(1, pending.operations().size());
            final var cancelled = new PluginCatalogClient.DownloadControl();
            final var cancelledResult = market.installOrUpdate(plugin, release, cancelled, progress -> {
                        if (progress.receivedBytes() > 0) cancelled.cancel();
                    })
                    .toCompletableFuture()
                    .get(5, TimeUnit.SECONDS);
            assertEquals("PLUGIN_DOWNLOAD_CANCELLED", cancelledResult.code());
            assertFalse(cancelledResult.accepted());
            assertTrue(
                    metricsReported.await(5, TimeUnit.SECONDS), "Successful installs must report downloads off-thread");
            assertEquals(2, metricsReports.get(), "Only completed downloads report metrics");
            assertEquals(1, pending.operations().size());
            assertTrue(java.nio.file.Files.exists(
                    Path.of(pending.operations().get(0).stagedJar())));
            assertTrue(pending.apply().applied());
            org.junit.jupiter.api.Assertions.assertArrayEquals(
                    jar, java.nio.file.Files.readAllBytes(home.resolve("plugins/dev.market.jar")));
        }
    }

    @Test
    void resolvesAllRowsFromOneBackgroundReadAndRefreshesChangedLocalState() throws Exception {
        final AtomicInteger reads = new AtomicInteger();
        final AtomicReference<List<PluginInfo>> installed = new AtomicReference<>(List.of());
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicReference<Boolean> readOnEdt = new AtomicReference<>();
        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, () -> {
                    reads.incrementAndGet();
                    readOnEdt.set(SwingUtilities.isEventDispatchThread());
                    entered.countDown();
                    try {
                        if (!release.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("test read timed out");
                    } catch (InterruptedException failure) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(failure);
                    }
                    return installed.get();
                });
                var market = new PluginMarketService(
                        home,
                        new PluginCatalogClient(),
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        new PendingPluginOperations(home),
                        mgmt,
                        () -> Optional.of("5.3.04"),
                        dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                        ignored -> {})) {
            final var rows = java.util.stream.IntStream.range(0, 29)
                    .mapToObj(i -> createPlugin("dev.plugin" + i, "1.0.0", "5.3.04", "[0.67.0,1.0.0)"))
                    .toList();
            final var catalog =
                    new PluginCatalog(PluginCatalog.FORMAT, 2, 1, Instant.now(), "0".repeat(64), "test-key", rows);
            final AtomicReference<java.util.concurrent.CompletableFuture<PluginMarketService.MarketSnapshot>> request =
                    new AtomicReference<>();
            try {
                SwingUtilities.invokeAndWait(
                        () -> request.set(market.snapshot(catalog).toCompletableFuture()));
                assertTrue(entered.await(5, TimeUnit.SECONDS));
                final CountDownLatch heartbeat = new CountDownLatch(1);
                SwingUtilities.invokeLater(heartbeat::countDown);
                assertTrue(heartbeat.await(2, TimeUnit.SECONDS), "slow disk must not block EDT");
                assertFalse(readOnEdt.get());
            } finally {
                release.countDown();
            }
            final var first = request.get().get(5, TimeUnit.SECONDS);
            assertEquals(1, reads.get());
            assertEquals(29, first.statuses().size());
            assertEquals(
                    StatusType.NOT_INSTALLED,
                    first.statuses().get("dev.plugin0").type());
            installed.set(List.of(new PluginInfo(
                    "dev.plugin0",
                    "Plugin",
                    "1.0.0",
                    "",
                    "ENABLED",
                    "ENABLED",
                    false,
                    Optional.empty(),
                    "workflow",
                    List.of())));
            final var second = market.snapshot(catalog).toCompletableFuture().get(5, TimeUnit.SECONDS);
            assertEquals(2, reads.get());
            assertEquals(
                    StatusType.INSTALLED, second.statuses().get("dev.plugin0").type());
            assertEquals(
                    StatusType.NOT_INSTALLED,
                    first.statuses().get("dev.plugin0").type());
        }
    }

    @Test
    void stableInstallationDoesNotOfferPreviewRelease() {
        final RuntimePluginManagementService mgmt =
                new RuntimePluginManagementService(home, () -> Optional.empty(), List::of);
        final CatalogRelease stableRelease = createRelease("1.0.0", "5.3.04", "[0.67.0,1.0.0)");
        final CatalogRelease previewRelease = new CatalogRelease(
                "2.0.0",
                CatalogRelease.CHANNEL_PREVIEW,
                CatalogRelease.STATUS_ACTIVE,
                Instant.parse("2026-10-14T10:00:00Z"),
                "workflow",
                List.of("test"),
                "[0.67.0,1.0.0)",
                true,
                List.of("5.3.04"),
                List.of("windows-x64"),
                List.of(),
                List.of(new CatalogPermission("turboism.file.read", "application", "Reads files")),
                "https://github.com/turboism/test/releases/tag/v2.0.0",
                Optional.empty(),
                new CatalogArtifact(
                        "application/java-archive",
                        "test-2.0.0.jar",
                        "https://github.com/turboism/test/releases/download/v2.0.0/test-2.0.0.jar",
                        "0".repeat(64),
                        "1".repeat(64),
                        1024L));
        final CatalogPlugin plugin = new CatalogPlugin(
                "dev.preview.only",
                "preview-only",
                "Preview Only",
                "Summary",
                "official",
                "Author",
                "MIT",
                "https://github.com/turboism/test",
                "https://github.com/turboism/test/issues",
                Map.of(),
                List.of(stableRelease, previewRelease));

        try (var service = mgmt;
                var market = new PluginMarketService(
                        home,
                        new PluginCatalogClient(),
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        new PendingPluginOperations(home),
                        service,
                        () -> Optional.of("5.3.04"),
                        dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                        dev.turboism.core.FrameworkBuildInfo.Channel.STABLE,
                        ignored -> {})) {
            final PluginMarketStatus status = market.resolveStatus(plugin);
            assertEquals(StatusType.NOT_INSTALLED, status.type());
            assertEquals("1.0.0", status.targetRelease().orElseThrow().version());
        }
    }

    @Test
    void installedPluginWithoutCompatibleReleaseStaysInstalled() {
        final List<PluginInfo> installed = List.of(new PluginInfo(
                "dev.preview.only",
                "Preview Only",
                "0.68.1",
                "",
                "ENABLED",
                "ENABLED",
                false,
                Optional.empty(),
                "workflow",
                List.of()));
        final RuntimePluginManagementService mgmt =
                new RuntimePluginManagementService(home, () -> Optional.empty(), () -> installed);
        final CatalogRelease previewOnly = new CatalogRelease(
                "0.68.1",
                CatalogRelease.CHANNEL_PREVIEW,
                CatalogRelease.STATUS_ACTIVE,
                Instant.parse("2026-10-13T10:00:00Z"),
                "workflow",
                List.of("test"),
                "[0.67.0,1.0.0)",
                true,
                List.of("5.3.04"),
                List.of("windows-x64"),
                List.of(),
                List.of(new CatalogPermission("turboism.file.read", "application", "Reads files")),
                "https://github.com/turboism/test/releases/tag/v0.68.1",
                Optional.empty(),
                new CatalogArtifact(
                        "application/java-archive",
                        "test-0.68.1.jar",
                        "https://github.com/turboism/test/releases/download/v0.68.1/test-0.68.1.jar",
                        "0".repeat(64),
                        "1".repeat(64),
                        1024L));
        final CatalogPlugin plugin = new CatalogPlugin(
                "dev.preview.only",
                "preview-only",
                "Preview Only",
                "Summary",
                "official",
                "Author",
                "MIT",
                "https://github.com/turboism/test",
                "https://github.com/turboism/test/issues",
                Map.of(),
                List.of(previewOnly));

        try (var service = mgmt;
                var market = new PluginMarketService(
                        home,
                        new PluginCatalogClient(),
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        new PendingPluginOperations(home),
                        service,
                        () -> Optional.of("5.3.04"),
                        dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                        dev.turboism.core.FrameworkBuildInfo.Channel.STABLE,
                        ignored -> {})) {
            final PluginMarketStatus status = market.resolveStatus(plugin);
            assertEquals(StatusType.INSTALLED, status.type());
            assertEquals("0.68.1", status.installedVersion().orElseThrow());
            assertTrue(status.targetRelease().isEmpty());
            assertTrue(
                    status.reason().orElseThrow().contains("channel"),
                    "the reason must explain that the only releases are on another channel");
        }
    }

    @Test
    void missingRequiredDependencyMarksReleaseIncompatible() {
        final RuntimePluginManagementService mgmt =
                new RuntimePluginManagementService(home, () -> Optional.empty(), List::of);
        final CatalogRelease base = createRelease("1.0.0", "5.3.04", "[0.67.0,1.0.0)");
        final CatalogRelease dependent = new CatalogRelease(
                base.version(),
                base.channel(),
                base.status(),
                base.publishedAt(),
                base.category(),
                base.tags(),
                base.turboismApi(),
                base.requiresCubism(),
                base.cubismVersions(),
                base.platforms(),
                List.of(new PluginCatalog.CatalogDependency(
                        "dev.missing.provider",
                        "[0.1.0,1.0.0)",
                        PluginCatalog.CatalogDependency.TYPE_REQUIRED,
                        "after",
                        Optional.empty())),
                base.permissions(),
                base.releaseUrl(),
                base.sourceRevision(),
                base.artifact());
        final CatalogPlugin plugin = new CatalogPlugin(
                "dev.needs.provider",
                "needs-provider",
                "Needs Provider",
                "Summary",
                "official",
                "Author",
                "MIT",
                "https://github.com/turboism/test",
                "https://github.com/turboism/test/issues",
                Map.of(),
                List.of(dependent));

        try (var service = mgmt;
                var market = new PluginMarketService(
                        home,
                        new PluginCatalogClient(),
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        new PendingPluginOperations(home),
                        service,
                        () -> Optional.of("5.3.04"),
                        dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                        ignored -> {})) {
            final PluginMarketStatus status = market.resolveStatus(plugin);
            assertEquals(StatusType.INCOMPATIBLE, status.type());
            assertTrue(status.reason().orElseThrow().contains("dev.missing.provider"));
        }
    }

    @Test
    void runtimeLoadFailureIsReportedEvenWhenThePluginNeverLoaded() {
        final RuntimePluginManagementService mgmt =
                new RuntimePluginManagementService(home, () -> Optional.empty(), List::of);
        final CatalogPlugin plugin = createPlugin("dev.broken", "0.1.0", "5.3.04", "[0.67.0,1.0.0)");

        try (var service = mgmt;
                var market = new PluginMarketService(
                        home,
                        new PluginCatalogClient(),
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        new PendingPluginOperations(home),
                        service,
                        () -> Optional.of("5.3.04"),
                        dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                        ignored -> {})) {
            market.bindLoadFailures(() -> Map.of("dev.broken", "dev/turboism/sdk/New"));

            final PluginMarketStatus status = market.resolveStatus(plugin);

            assertEquals(StatusType.LOAD_FAILED, status.type());
            assertTrue(status.reason().orElseThrow().contains("dev/turboism/sdk/New"));
        }
    }

    @Test
    void requiredDependencyProvidedByCatalogDoesNotBlockInstall() throws Exception {
        final RuntimePluginManagementService mgmt =
                new RuntimePluginManagementService(home, () -> Optional.empty(), List::of);
        final CatalogPlugin provider = createPlugin("dev.missing.provider", "0.5.0", "5.3.04", "[0.67.0,1.0.0)");
        final CatalogRelease base = createRelease("1.0.0", "5.3.04", "[0.67.0,1.0.0)");
        final CatalogRelease dependent = new CatalogRelease(
                base.version(),
                base.channel(),
                base.status(),
                base.publishedAt(),
                base.category(),
                base.tags(),
                base.turboismApi(),
                base.requiresCubism(),
                base.cubismVersions(),
                base.platforms(),
                List.of(new PluginCatalog.CatalogDependency(
                        "dev.missing.provider",
                        "[0.1.0,1.0.0)",
                        PluginCatalog.CatalogDependency.TYPE_REQUIRED,
                        "after",
                        Optional.empty())),
                base.permissions(),
                base.releaseUrl(),
                base.sourceRevision(),
                base.artifact());
        final CatalogPlugin consumer = new CatalogPlugin(
                "dev.needs.provider",
                "needs-provider",
                "Needs Provider",
                "Summary",
                "official",
                "Author",
                "MIT",
                "https://github.com/turboism/test",
                "https://github.com/turboism/test/issues",
                Map.of(),
                List.of(dependent));
        final PluginCatalog catalog = new PluginCatalog(
                PluginCatalog.FORMAT, 2, 1, Instant.now(), "0".repeat(64), "test-key", List.of(provider, consumer));

        try (var service = mgmt;
                var market = new PluginMarketService(
                        home,
                        new PluginCatalogClient(),
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        new PendingPluginOperations(home),
                        service,
                        () -> Optional.of("5.3.04"),
                        dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                        ignored -> {})) {
            final var snapshot = market.snapshot(catalog).toCompletableFuture().get(5, TimeUnit.SECONDS);
            assertEquals(
                    StatusType.NOT_INSTALLED,
                    snapshot.statuses().get("dev.needs.provider").type());
            assertEquals(
                    StatusType.NOT_INSTALLED,
                    snapshot.statuses().get("dev.missing.provider").type());
        }
    }

    @Test
    void resolvesStatusCorrectlyAcrossAllStates() {
        final List<PluginInfo> installed = List.of(
                new PluginInfo(
                        "dev.installed",
                        "Installed Plugin",
                        "1.0.0",
                        "",
                        "ENABLED",
                        "ENABLED",
                        false,
                        Optional.empty(),
                        "workflow",
                        List.of()),
                new PluginInfo(
                        "dev.updatable",
                        "Updatable Plugin",
                        "1.0.0",
                        "",
                        "ENABLED",
                        "ENABLED",
                        false,
                        Optional.empty(),
                        "workflow",
                        List.of()));

        final RuntimePluginManagementService mgmt =
                new RuntimePluginManagementService(home, () -> Optional.empty(), () -> installed);

        final PluginMarketService market = new PluginMarketService(
                home,
                new PluginCatalogClient(),
                new PluginCatalogVerifier(),
                new PluginCatalogStateStore(home),
                new PendingPluginOperations(home),
                mgmt,
                () -> Optional.of("5.3.04"),
                dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                ignored -> {});

        // 1. Installed and up to date
        final CatalogPlugin p1 = createPlugin("dev.installed", "1.0.0", "5.3.04", "[0.67.0,1.0.0)");
        final PluginMarketStatus st1 = market.resolveStatus(p1);
        assertEquals(StatusType.INSTALLED, st1.type());
        assertEquals("1.0.0", st1.installedVersion().orElseThrow());

        // 2. Update available
        final CatalogPlugin p2 = createPlugin("dev.updatable", "1.2.0", "5.3.04", "[0.67.0,1.0.0)");
        final PluginMarketStatus st2 = market.resolveStatus(p2);
        assertEquals(StatusType.UPDATE_AVAILABLE, st2.type());
        assertEquals("1.0.0", st2.installedVersion().orElseThrow());
        assertEquals("1.2.0", st2.targetRelease().orElseThrow().version());

        // 3. Not installed
        final CatalogPlugin p3 = createPlugin("dev.fresh", "0.5.0", "5.3.04", "[0.67.0,1.0.0)");
        final PluginMarketStatus st3 = market.resolveStatus(p3);
        assertEquals(StatusType.NOT_INSTALLED, st3.type());
        assertTrue(st3.installedVersion().isEmpty());
        assertEquals("0.5.0", st3.targetRelease().orElseThrow().version());

        // 4. Incompatible due to Cubism version
        final CatalogPlugin p4 = createPlugin("dev.cubism.incompat", "2.0.0", "5.0.00", "[0.67.0,1.0.0)");
        final PluginMarketStatus st4 = market.resolveStatus(p4);
        assertEquals(StatusType.INCOMPATIBLE, st4.type());
        assertTrue(st4.reason().orElseThrow().contains("Cubism"));

        // 5. Incompatible due to Turboism API
        final CatalogPlugin p5 = createPlugin("dev.api.incompat", "2.0.0", "5.3.04", "[0.1.0,0.2.0)");
        final PluginMarketStatus st5 = market.resolveStatus(p5);
        assertEquals(StatusType.INCOMPATIBLE, st5.type());
        assertTrue(st5.reason().orElseThrow().contains("API"));
        assertTrue(st5.reason()
                .orElseThrow()
                .contains(dev.turboism.core.FrameworkBuildInfo.current()
                        .apiVersion()
                        .toString()));
    }

    @Test
    void localizesPluginNameAndSummaryWithFallbackHierarchy() {
        final CatalogPlugin plugin = new CatalogPlugin(
                "dev.test.i18n",
                "test-i18n",
                "English Name",
                "English Summary",
                "official",
                "Author",
                "MIT",
                "https://github.com/turboism/test",
                "https://github.com/turboism/test/issues",
                Map.of(
                        "zh-Hans", new CatalogLocalization("简体中文名称", "简体中文摘要"),
                        "zh-Hant", new CatalogLocalization("繁體中文名稱", "繁體中文摘要"),
                        "ja", new CatalogLocalization("日本語の名前", "日本語の概要")),
                List.of(createRelease("1.0.0", "5.3.04", "[0.67.0,1.0.0)")));

        // Exact match
        final var zhHans = PluginMarketService.localizePlugin(plugin, Locale.SIMPLIFIED_CHINESE);
        assertEquals("简体中文名称", zhHans.name());
        assertEquals("简体中文摘要", zhHans.summary());

        // Traditional Chinese
        final var zhHant = PluginMarketService.localizePlugin(plugin, Locale.TRADITIONAL_CHINESE);
        assertEquals("繁體中文名稱", zhHant.name());
        assertEquals("繁體中文摘要", zhHant.summary());

        // Japanese
        final var ja = PluginMarketService.localizePlugin(plugin, Locale.JAPANESE);
        assertEquals("日本語の名前", ja.name());
        assertEquals("日本語の概要", ja.summary());

        // Fallback to English for Korean
        final var ko = PluginMarketService.localizePlugin(plugin, Locale.KOREAN);
        assertEquals("English Name", ko.name());
        assertEquals("English Summary", ko.summary());
    }

    @Test
    void pendingReadAndManagementFuturesSettleOnClose() throws Exception {
        installPluginJar(home, "dev.market.installed", "1.0.0");
        final PendingPluginOperations pending = new PendingPluginOperations(home);
        final CountDownLatch writeHoldStarted = new CountDownLatch(1);
        final CountDownLatch readHoldStarted = new CountDownLatch(2);
        final CountDownLatch releaseHold = new CountDownLatch(1);

        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, List::of);
                var market = new PluginMarketService(
                        home,
                        new PluginCatalogClient(),
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        pending,
                        mgmt,
                        Optional::empty,
                        dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                        ignored -> {})) {

            final var executorField = PluginMarketService.class.getDeclaredField("marketExecutor");
            executorField.setAccessible(true);
            final ExecutorService writeExecutor = (ExecutorService) executorField.get(market);

            final var readExecutorField = PluginMarketService.class.getDeclaredField("readExecutor");
            readExecutorField.setAccessible(true);
            final ExecutorService readExecutor = (ExecutorService) readExecutorField.get(market);

            try {
                writeExecutor.execute(() -> {
                    writeHoldStarted.countDown();
                    try {
                        releaseHold.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
                for (int i = 0; i < 2; i++) {
                    readExecutor.execute(() -> {
                        readHoldStarted.countDown();
                        try {
                            releaseHold.await();
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                    });
                }
                assertTrue(writeHoldStarted.await(5, TimeUnit.SECONDS), "Write worker did not start in time");
                assertTrue(readHoldStarted.await(5, TimeUnit.SECONDS), "Read workers did not start in time");

                // Submit queued read and management tasks to their respective lanes
                final var pendingRead =
                        market.loadReadme("dev.market.installed").toCompletableFuture();
                final var pendingMgmt = market.uninstall("dev.market.installed").toCompletableFuture();

                assertFalse(pendingRead.isDone());
                assertFalse(pendingMgmt.isDone());
                assertEquals(1, market.readQueueSize());
                assertEquals(1, market.queueSize());

                market.close();

                assertTrue(pendingRead.isDone(), "Queued read future must settle on close");
                assertTrue(pendingMgmt.isDone(), "Queued management future must settle on close");
                assertTrue(pendingRead.isCompletedExceptionally());
                assertTrue(pendingMgmt.isCompletedExceptionally());
                assertThrows(java.util.concurrent.CancellationException.class, pendingRead::join);
                assertThrows(java.util.concurrent.CancellationException.class, pendingMgmt::join);

                // Queued uninstall was cancelled and NEVER staged removal
                assertEquals(0, pending.operations().size());
                assertEquals(0, market.queueSize());
                assertEquals(0, market.readQueueSize());
            } finally {
                releaseHold.countDown();
            }

            assertTrue(writeExecutor.awaitTermination(5, TimeUnit.SECONDS));
            assertTrue(readExecutor.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test
    void operationsAfterCloseReturnDeterministicFailureWithoutSyncException() {
        final PendingPluginOperations pending = new PendingPluginOperations(home);
        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, List::of);
                var market = new PluginMarketService(
                        home,
                        new PluginCatalogClient(),
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        pending,
                        mgmt,
                        Optional::empty,
                        dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                        ignored -> {})) {

            market.close();

            final CatalogPlugin dummyPlugin = createPlugin("dev.closed", "1.0.0", "5.3.04", "[0.67.0,1.0.0)");
            final CatalogRelease dummyRelease = dummyPlugin.releases().get(0);
            final PluginCatalog emptyCatalog =
                    new PluginCatalog(PluginCatalog.FORMAT, 2, 1, Instant.now(), "0".repeat(64), "key", List.of());

            // Verify none of the calls throw synchronously, and all return completed exceptional futures
            final var readFuture = market.loadReadme("dev.closed").toCompletableFuture();
            final var catalogFuture = market.loadCatalog(false).toCompletableFuture();
            final var snapshotFuture = market.snapshot(emptyCatalog).toCompletableFuture();
            final var loadSnapshotFuture = market.loadSnapshot(false).toCompletableFuture();
            final var rollbackCheckFuture =
                    market.checkRollbackDependents("dev.closed", "0.9.0").toCompletableFuture();
            final var uninstallFuture = market.uninstall("dev.closed").toCompletableFuture();
            final var setEnabledFuture = market.setEnabled("dev.closed", true).toCompletableFuture();
            final var installFuture =
                    market.installOrUpdate(dummyPlugin, dummyRelease).toCompletableFuture();

            assertTrue(readFuture.isDone());
            assertTrue(readFuture.isCompletedExceptionally());
            assertTrue(catalogFuture.isDone());
            assertTrue(catalogFuture.isCompletedExceptionally());
            assertTrue(snapshotFuture.isDone());
            assertTrue(snapshotFuture.isCompletedExceptionally());
            assertTrue(loadSnapshotFuture.isDone());
            assertTrue(loadSnapshotFuture.isCompletedExceptionally());
            assertTrue(rollbackCheckFuture.isDone());
            assertTrue(rollbackCheckFuture.isCompletedExceptionally());
            assertTrue(uninstallFuture.isDone());
            assertTrue(uninstallFuture.isCompletedExceptionally());
            assertTrue(setEnabledFuture.isDone());
            assertTrue(setEnabledFuture.isCompletedExceptionally());
            assertTrue(installFuture.isDone());
            assertTrue(installFuture.isCompletedExceptionally());

            final ExecutionException ex = assertThrows(ExecutionException.class, () -> uninstallFuture.get());
            assertInstanceOf(RejectedExecutionException.class, ex.getCause());
            final ExecutionException readEx = assertThrows(ExecutionException.class, () -> readFuture.get());
            assertInstanceOf(RejectedExecutionException.class, readEx.getCause());
        }
    }

    @Test
    void boundedQueueRejectionReturnsDeterministicTerminalFailure() throws Exception {
        installPluginJar(home, "plugin.one", "1.0.0");
        final PendingPluginOperations pending = new PendingPluginOperations(home);
        final CountDownLatch holdStarted = new CountDownLatch(1);
        final CountDownLatch releaseHold = new CountDownLatch(1);

        // Bounded queue capacity = 1
        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, List::of);
                var market = new PluginMarketService(
                        home,
                        new PluginCatalogClient(),
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        pending,
                        mgmt,
                        Optional::empty,
                        dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                        dev.turboism.core.FrameworkBuildInfo.current().channel(),
                        ignored -> {},
                        1)) {

            final var executorField = PluginMarketService.class.getDeclaredField("marketExecutor");
            executorField.setAccessible(true);
            final ExecutorService executor = (ExecutorService) executorField.get(market);

            try {
                executor.execute(() -> {
                    holdStarted.countDown();
                    try {
                        releaseHold.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
                assertTrue(holdStarted.await(5, TimeUnit.SECONDS));

                // Task 1: fills the single queue slot (plugin.one is installed)
                final var task1 = market.uninstall("plugin.one").toCompletableFuture();
                assertEquals(1, market.queueSize());
                assertFalse(task1.isDone());

                // Task 2: overflows the queue capacity of 1
                final var task2 = market.uninstall("plugin.two").toCompletableFuture();

                // Task 2 must not throw synchronously and must complete exceptionally
                assertTrue(task2.isDone(), "Overflow task must settle immediately");
                assertTrue(task2.isCompletedExceptionally());
                final ExecutionException ex = assertThrows(ExecutionException.class, () -> task2.get());
                assertInstanceOf(RejectedExecutionException.class, ex.getCause());

                // Release worker; task 1 must execute normally
                releaseHold.countDown();
                final var res1 = task1.get(5, TimeUnit.SECONDS);
                assertTrue(res1.accepted());

                // Only plugin.one was staged for removal; plugin.two was never touched
                assertEquals(1, pending.operations().size());
                assertEquals("plugin.one", pending.operations().get(0).pluginId());
            } finally {
                releaseHold.countDown();
            }
        }
    }

    @Test
    void cancelQueuedRemovalPreventsExecutionAndFreesQueue() throws Exception {
        installPluginJar(home, "dev.market.to.cancel", "1.0.0");
        final PendingPluginOperations pending = new PendingPluginOperations(home);
        final CountDownLatch holdStarted = new CountDownLatch(1);
        final CountDownLatch releaseHold = new CountDownLatch(1);

        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, List::of);
                var market = new PluginMarketService(
                        home,
                        new PluginCatalogClient(),
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        pending,
                        mgmt,
                        Optional::empty,
                        dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                        ignored -> {})) {

            final var executorField = PluginMarketService.class.getDeclaredField("marketExecutor");
            executorField.setAccessible(true);
            final ExecutorService executor = (ExecutorService) executorField.get(market);

            try {
                executor.execute(() -> {
                    holdStarted.countDown();
                    try {
                        releaseHold.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
                assertTrue(holdStarted.await(5, TimeUnit.SECONDS));

                final var uninstallFuture =
                        market.uninstall("dev.market.to.cancel").toCompletableFuture();
                assertEquals(1, market.queueSize());
                assertFalse(uninstallFuture.isDone());

                // Cancel the queued removal while it is still waiting
                final boolean cancelled = uninstallFuture.cancel(true);
                assertTrue(cancelled, "Queued task must admit cancellation");
                assertTrue(uninstallFuture.isCancelled());
                assertTrue(uninstallFuture.isDone());
                assertEquals(0, market.queueSize(), "Cancelled task must be freed from queue");

                // Second cancel call must be idempotent (returns true per CompletableFuture contract, stays cancelled)
                final boolean secondCancel = uninstallFuture.cancel(true);
                assertTrue(secondCancel, "Repeated cancel call must return true");
                assertTrue(uninstallFuture.isCancelled(), "Future must remain cancelled");

                releaseHold.countDown();
                final CountDownLatch quiescent = new CountDownLatch(1);
                executor.execute(quiescent::countDown);
                assertTrue(quiescent.await(5, TimeUnit.SECONDS));

                // Verify uninstall was never executed on the installed plugin
                assertEquals(0, pending.operations().size());
            } finally {
                releaseHold.countDown();
            }
        }
    }

    @Test
    void cancelDeniedOnceOperationStartsRunning() throws Exception {
        final byte[] jar = PluginManagementPackageFixture.pluginJarBytes("dev.market.commit", "1.0.0");
        final Path source = java.nio.file.Files.write(home.resolve("source-commit.jar"), jar);
        final var prepared = (dev.turboism.distribution.LocalPluginJarPreparer.Prepared)
                new dev.turboism.distribution.LocalPluginJarPreparer().prepare(source, home.resolve("fixture-commit"));
        final var artifact = new CatalogArtifact(
                "application/java-archive",
                "test.jar",
                "https://github.com/turboism/test/releases/download/v1/test.jar",
                prepared.value().jarSha256(),
                prepared.value().descriptorSha256(),
                jar.length);
        final var release = new CatalogRelease(
                "1.0.0",
                "stable",
                "active",
                Instant.now(),
                "workflow",
                List.of(),
                "[0.67.0,1.0.0)",
                false,
                List.of(),
                List.of("windows-x64"),
                List.of(),
                List.of(),
                "https://github.com/turboism/test/releases/tag/v1",
                Optional.empty(),
                artifact,
                false);
        final var plugin = new CatalogPlugin(
                "dev.market.commit",
                "market",
                "Market Commit",
                "",
                "official",
                "Test",
                "MIT",
                "https://github.com/turboism/test",
                "https://github.com/turboism/test/issues",
                Map.of(),
                List.of(release));

        final CountDownLatch downloadEntered = new CountDownLatch(1);
        final CountDownLatch releaseDownload = new CountDownLatch(1);

        final PluginCatalogClient client = new PluginCatalogClient(
                PluginCatalogClient.CATALOG_URI,
                PluginCatalogClient.SIGNATURE_URI,
                java.time.Duration.ofSeconds(5),
                uri -> new java.net.HttpURLConnection(uri.toURL()) {
                    public void connect() {}

                    public void disconnect() {}

                    public boolean usingProxy() {
                        return false;
                    }

                    public int getResponseCode() {
                        return 200;
                    }

                    public long getContentLengthLong() {
                        return jar.length;
                    }

                    public java.io.InputStream getInputStream() {
                        downloadEntered.countDown();
                        try {
                            if (!releaseDownload.await(5, TimeUnit.SECONDS)) {
                                throw new IllegalStateException("Test timed out waiting for download release");
                            }
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            throw new IllegalStateException(e);
                        }
                        return new java.io.ByteArrayInputStream(jar);
                    }
                });

        final PendingPluginOperations pending = new PendingPluginOperations(home);
        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, List::of);
                var market = new PluginMarketService(
                        home,
                        client,
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        pending,
                        mgmt,
                        Optional::empty,
                        dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                        ignored -> {},
                        offlineMetricsClient())) {

            final DownloadControl control = new DownloadControl();
            try {
                final var installFuture = market.installOrUpdate(plugin, release, control, ignored -> {})
                        .toCompletableFuture();

                // Wait until worker starts running the task and enters download
                assertTrue(downloadEntered.await(5, TimeUnit.SECONDS), "Download did not start in time");

                // Attempting to cancel while running must be denied
                final boolean cancelAdmitted = installFuture.cancel(true);
                assertFalse(cancelAdmitted, "Cancellation must be denied once execution has started");
                assertFalse(installFuture.isCancelled(), "Future must not claim cancelled when running");

                // Release download to let real staged install commit
                releaseDownload.countDown();

                final var result = installFuture.get(5, TimeUnit.SECONDS);
                assertTrue(result.accepted());
                assertEquals(1, pending.operations().size());
                assertTrue(java.nio.file.Files.exists(
                        Path.of(pending.operations().get(0).stagedJar())));
                assertTrue(pending.apply().applied());
            } finally {
                releaseDownload.countDown();
                market.close();
                awaitMarketExecutorsTerminated(market);
            }
        }
    }

    @Test
    void closeDuringActiveDownloadCancelsCooperativelyBeforeCommit() throws Exception {
        final byte[] jar = PluginManagementPackageFixture.pluginJarBytes("dev.market.close", "1.0.0");
        final Path source = java.nio.file.Files.write(home.resolve("source-close.jar"), jar);
        final var prepared = (dev.turboism.distribution.LocalPluginJarPreparer.Prepared)
                new dev.turboism.distribution.LocalPluginJarPreparer().prepare(source, home.resolve("fixture-close"));
        final var artifact = new CatalogArtifact(
                "application/java-archive",
                "test.jar",
                "https://github.com/turboism/test/releases/download/v1/test.jar",
                prepared.value().jarSha256(),
                prepared.value().descriptorSha256(),
                jar.length);
        final var release = new CatalogRelease(
                "1.0.0",
                "stable",
                "active",
                Instant.now(),
                "workflow",
                List.of(),
                "[0.67.0,1.0.0)",
                false,
                List.of(),
                List.of("windows-x64"),
                List.of(),
                List.of(),
                "https://github.com/turboism/test/releases/tag/v1",
                Optional.empty(),
                artifact,
                false);
        final var plugin = new CatalogPlugin(
                "dev.market.close",
                "market",
                "Market Close",
                "",
                "official",
                "Test",
                "MIT",
                "https://github.com/turboism/test",
                "https://github.com/turboism/test/issues",
                Map.of(),
                List.of(release));

        final CountDownLatch downloadEntered = new CountDownLatch(1);
        final CountDownLatch downloadBlocked = new CountDownLatch(1);
        final PluginCatalogClient client = new PluginCatalogClient(
                PluginCatalogClient.CATALOG_URI,
                PluginCatalogClient.SIGNATURE_URI,
                java.time.Duration.ofSeconds(5),
                uri -> new java.net.HttpURLConnection(uri.toURL()) {
                    public void connect() {}

                    public void disconnect() {
                        downloadBlocked.countDown();
                    }

                    public boolean usingProxy() {
                        return false;
                    }

                    public int getResponseCode() {
                        return 200;
                    }

                    public long getContentLengthLong() {
                        return jar.length;
                    }

                    public java.io.InputStream getInputStream() {
                        return new java.io.InputStream() {
                            int pos = 0;

                            @Override
                            public int read() throws java.io.IOException {
                                if (pos == 0) {
                                    pos++;
                                    return jar[0];
                                }
                                downloadEntered.countDown();
                                try {
                                    downloadBlocked.await();
                                } catch (InterruptedException e) {
                                    Thread.currentThread().interrupt();
                                    throw new java.io.InterruptedIOException("Download interrupted");
                                }
                                throw new java.io.IOException("Stream closed");
                            }
                        };
                    }
                });

        final PendingPluginOperations pending = new PendingPluginOperations(home);
        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, List::of);
                var market = new PluginMarketService(
                        home,
                        client,
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        pending,
                        mgmt,
                        Optional::empty,
                        dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                        ignored -> {},
                        offlineMetricsClient())) {

            final DownloadControl control = new DownloadControl();
            try {
                final var installFuture = market.installOrUpdate(plugin, release, control, ignored -> {})
                        .toCompletableFuture();

                assertTrue(
                        downloadEntered.await(5, TimeUnit.SECONDS),
                        "Download did not enter read blocking state in time");

                // Close while download is stalled
                market.close();

                // Active download must be cooperatively cancelled and finish with rejected result
                final var result = installFuture.get(5, TimeUnit.SECONDS);
                assertEquals("PLUGIN_DOWNLOAD_CANCELLED", result.code());
                assertFalse(result.accepted());
                assertEquals(0, pending.operations().size(), "Cancelled install must not stage package");
            } finally {
                downloadBlocked.countDown();
            }
        }
    }

    @Test
    void futureClearsTaskReferenceOnCompletionAndCancellation() throws Exception {
        final PendingPluginOperations pending = new PendingPluginOperations(home);
        final CountDownLatch hold = new CountDownLatch(1);
        final CountDownLatch workerEntered = new CountDownLatch(1);

        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, List::of);
                var market = new PluginMarketService(
                        home,
                        new PluginCatalogClient(),
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        pending,
                        mgmt,
                        Optional::empty,
                        dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                        ignored -> {})) {

            final var taskField = Class.forName("dev.turboism.pluginmanagement.PluginMarketService$MarketFuture")
                    .getDeclaredField("task");
            taskField.setAccessible(true);

            final var executorField = PluginMarketService.class.getDeclaredField("marketExecutor");
            executorField.setAccessible(true);
            final ExecutorService executor = (ExecutorService) executorField.get(market);

            try {
                // 1. Normal completion clears task reference after executor barrier completes
                final var normalFuture = market.loadReadme("dev.test.readme").toCompletableFuture();
                final var res = normalFuture.get(5, TimeUnit.SECONDS);
                assertTrue(res.isEmpty());
                assertTrue(normalFuture.isDone());

                // Barrier ensures whenComplete callback on worker has finished
                final CountDownLatch barrier = new CountDownLatch(1);
                executor.execute(barrier::countDown);
                assertTrue(barrier.await(5, TimeUnit.SECONDS));
                assertNull(taskField.get(normalFuture), "Completed future must clear task reference");

                // 2. Cancellation clears task reference immediately
                executor.execute(() -> {
                    workerEntered.countDown();
                    try {
                        hold.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
                assertTrue(workerEntered.await(5, TimeUnit.SECONDS));

                final var cancelFuture = market.uninstall("dev.test.cancel").toCompletableFuture();
                assertNotNull(taskField.get(cancelFuture), "Queued future should hold task before completion");

                assertTrue(cancelFuture.cancel(true));
                assertTrue(cancelFuture.isDone());
                assertTrue(cancelFuture.isCancelled());
                assertNull(taskField.get(cancelFuture), "Cancelled future must clear task reference");
            } finally {
                hold.countDown();
            }
        }
    }

    private static CatalogPlugin createPlugin(
            final String id, final String version, final String cubismVersion, final String apiRange) {
        return new CatalogPlugin(
                id,
                id.substring(id.lastIndexOf('.') + 1),
                id,
                "Summary for " + id,
                "official",
                "Author",
                "MIT",
                "https://github.com/turboism/test",
                "https://github.com/turboism/test/issues",
                Map.of(),
                List.of(createRelease(version, cubismVersion, apiRange)));
    }

    private static CatalogRelease createRelease(
            final String version, final String cubismVersion, final String apiRange) {
        return new CatalogRelease(
                version,
                "stable",
                "active",
                Instant.parse("2026-10-13T10:00:00Z"),
                "workflow",
                List.of("test"),
                apiRange,
                true,
                List.of(cubismVersion),
                List.of("windows-x64"),
                List.of(),
                List.of(new CatalogPermission("turboism.file.read", "application", "Reads files")),
                "https://github.com/turboism/test/releases/tag/v" + version,
                Optional.empty(),
                new CatalogArtifact(
                        "application/java-archive",
                        "test-" + version + ".jar",
                        "https://github.com/turboism/test/releases/download/v" + version + "/test-" + version + ".jar",
                        "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
                        "fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210",
                        1024L),
                true // hotReload
                );
    }

    @Test
    void channelSupplierSwitchSynchronizesPreviewPluginCompatibility() throws Exception {
        final CatalogRelease previewRelease = new CatalogRelease(
                "1.1.0",
                PluginCatalog.CatalogRelease.CHANNEL_PREVIEW,
                "active",
                Instant.parse("2026-10-14T10:00:00Z"),
                "workflow",
                List.of("test"),
                "[0.1.0,2.0.0)",
                false,
                List.of(),
                List.of("windows-x64"),
                List.of(),
                List.of(),
                "https://github.com/turboism/test/releases/tag/v1.1.0",
                Optional.empty(),
                new CatalogArtifact(
                        "application/java-archive",
                        "test-1.1.0.jar",
                        "https://github.com/turboism/test/releases/download/v1.1.0/test-1.1.0.jar",
                        "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
                        "fedcba9876543210fedcba9876543210fedcba9876543210fedcba9876543210",
                        1024L),
                false);
        final CatalogPlugin previewPlugin = new CatalogPlugin(
                "dev.turboism.plugin.preview",
                "preview",
                "Preview Plugin",
                "Preview",
                "official",
                "Author",
                "MIT",
                "https://github.com/turboism/test",
                "https://github.com/turboism/test/issues",
                Map.of(),
                List.of(previewRelease));
        final PluginCatalog catalog = new PluginCatalog(
                PluginCatalog.FORMAT, 2, 1L, Instant.now(), "0".repeat(64), "test-key", List.of(previewPlugin));
        final AtomicReference<dev.turboism.core.FrameworkBuildInfo.Channel> activeChannel =
                new AtomicReference<>(dev.turboism.core.FrameworkBuildInfo.Channel.STABLE);
        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, List::of);
                var market = new PluginMarketService(
                        home,
                        new PluginCatalogClient(),
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        new PendingPluginOperations(home),
                        mgmt,
                        Optional::empty,
                        dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                        ignored -> {})) {
            market.bindChannelSupplier(activeChannel::get);
            final var stableSnapshot =
                    market.snapshot(catalog).toCompletableFuture().get(5, TimeUnit.SECONDS);
            assertEquals(
                    StatusType.INCOMPATIBLE,
                    stableSnapshot.statuses().get("dev.turboism.plugin.preview").type());

            activeChannel.set(dev.turboism.core.FrameworkBuildInfo.Channel.BETA);
            final var betaSnapshot =
                    market.snapshot(catalog).toCompletableFuture().get(5, TimeUnit.SECONDS);
            assertEquals(
                    StatusType.NOT_INSTALLED,
                    betaSnapshot.statuses().get("dev.turboism.plugin.preview").type());
        }
    }

    @Test
    void compatibleReleasesAreSortedNewestToOldestAndExcludeIncompatibleOrYanked() throws Exception {
        final String apiRange = "[0.1.0,2.0.0)";
        final CatalogRelease v100 = createRelease("1.0.0", "5.3.04", apiRange);
        final CatalogRelease v120 = createRelease("1.2.0", "5.3.04", apiRange);
        final CatalogRelease v110 = createRelease("1.1.0", "5.3.04", apiRange);
        final CatalogRelease incompat = createRelease("2.0.0", "5.0.00", apiRange);
        final CatalogRelease yanked = new CatalogRelease(
                "1.3.0",
                "stable",
                "yanked",
                Instant.parse("2026-10-15T10:00:00Z"),
                "workflow",
                List.of("test"),
                apiRange,
                true,
                List.of("5.3.04"),
                List.of("windows-x64"),
                List.of(),
                List.of(),
                "https://github.com/turboism/test/releases/tag/v1.3.0",
                Optional.empty(),
                v120.artifact(),
                true);
        final CatalogPlugin multi = new CatalogPlugin(
                "dev.turboism.multi",
                "multi",
                "Multi",
                "Multi version plugin",
                "official",
                "Author",
                "MIT",
                "https://github.com/turboism/test",
                "https://github.com/turboism/test/issues",
                Map.of(),
                List.of(v100, incompat, v120, yanked, v110));

        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, List::of);
                var market = new PluginMarketService(
                        home,
                        new PluginCatalogClient(),
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        new PendingPluginOperations(home),
                        mgmt,
                        () -> Optional.of("5.3.04"),
                        dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                        ignored -> {})) {
            final PluginMarketStatus status = market.resolveStatus(multi);
            assertEquals(
                    List.of("1.2.0", "1.1.0", "1.0.0"),
                    status.compatibleReleases().stream()
                            .map(CatalogRelease::version)
                            .toList());
        }
    }

    @Test
    void installOrUpdateBlocksDowngradeByDefaultAndDetectsBrokenDependents() throws Exception {
        final String baseId = "required.plugin";
        final String depId = "dev.turboism.dependent";
        installPluginJar(home, baseId, "1.5.0");

        // Install a real dependent plugin JAR declaring a required dependency on required.plugin [1.0.0,2.0.0).
        final Path pluginsDir = Files.createDirectories(home.resolve("plugins"));
        Files.write(
                pluginsDir.resolve(depId + ".jar"),
                PluginManagementPackageFixture.detailedPluginJarBytes(depId, "1.0.0"));

        final List<PluginInfo> installed = List.of(
                new PluginInfo(
                        baseId,
                        "Required Base",
                        "1.5.0",
                        "",
                        "ENABLED",
                        "ENABLED",
                        false,
                        Optional.empty(),
                        "core",
                        List.of()),
                new PluginInfo(
                        depId,
                        "Dependent",
                        "1.0.0",
                        "",
                        "ENABLED",
                        "ENABLED",
                        false,
                        Optional.empty(),
                        "workflow",
                        List.of()));

        final CatalogRelease v090 = createRelease("0.9.0", "5.3.04", "[0.1.0,2.0.0)");
        final CatalogPlugin basePlugin = new CatalogPlugin(
                baseId,
                "required-base",
                "Required Base",
                "Base plugin",
                "official",
                "Author",
                "MIT",
                "https://github.com/turboism/test",
                "https://github.com/turboism/test/issues",
                Map.of(),
                List.of(v090));

        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, () -> installed);
                var market = new PluginMarketService(
                        home,
                        new PluginCatalogClient(),
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        new PendingPluginOperations(home),
                        mgmt,
                        () -> Optional.of("5.3.04"),
                        dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                        ignored -> {})) {
            final var rejected = market.installOrUpdate(basePlugin, v090)
                    .toCompletableFuture()
                    .get(5, TimeUnit.SECONDS);
            assertFalse(rejected.accepted());
            assertEquals("PLUGIN_DOWNGRADE_NOT_ALLOWED", rejected.code());

            final List<String> broken = market.checkRollbackDependents(baseId, "0.9.0")
                    .toCompletableFuture()
                    .get(5, TimeUnit.SECONDS);
            assertEquals(1, broken.size());
            assertTrue(broken.get(0).contains("Dependent"));
            assertTrue(broken.get(0).contains("[1.0.0,2.0.0)"));
        }
    }

    @Test
    void loadReadmeFetchesAndCachesRemoteMarkdownAndHandlesOfflineGracefully() throws Exception {
        final AtomicInteger hits = new AtomicInteger();
        final String markdown = "# Remote Plugin\n\nFetched from directory.";
        final PluginCatalogClient remoteClient = new PluginCatalogClient(
                PluginCatalogClient.CATALOG_URI,
                PluginCatalogClient.SIGNATURE_URI,
                java.time.Duration.ofSeconds(5),
                uri -> {
                    hits.incrementAndGet();
                    if (uri.toString().endsWith("/README.md")) {
                        return new java.net.HttpURLConnection(uri.toURL()) {
                            @Override
                            public void disconnect() {}

                            @Override
                            public boolean usingProxy() {
                                return false;
                            }

                            @Override
                            public void connect() {}

                            @Override
                            public int getResponseCode() {
                                return 200;
                            }

                            @Override
                            public java.io.InputStream getInputStream() {
                                return new java.io.ByteArrayInputStream(
                                        markdown.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                            }
                        };
                    }
                    throw new java.io.IOException("Simulated offline");
                });

        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, List::of);
                var market = new PluginMarketService(
                        home,
                        remoteClient,
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        new PendingPluginOperations(home),
                        mgmt,
                        Optional::empty,
                        dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                        ignored -> {})) {
            final Optional<String> first = market.loadReadme(7L, "dev.turboism.remote", "1.0.0", Locale.ENGLISH)
                    .toCompletableFuture()
                    .get(5, TimeUnit.SECONDS);
            assertEquals(Optional.of(markdown), first);
            assertEquals(1, hits.get());

            // Second call must hit in-memory LRU cache without another network request.
            final Optional<String> second = market.loadReadme(7L, "dev.turboism.remote", "1.0.0", Locale.ENGLISH)
                    .toCompletableFuture()
                    .get(5, TimeUnit.SECONDS);
            assertEquals(Optional.of(markdown), second);
            assertEquals(1, hits.get());

            // Offline / IO error for a different locale returns empty cleanly without throwing.
            final Optional<String> offline = market.loadReadme(7L, "dev.turboism.remote", "1.0.0", Locale.JAPANESE)
                    .toCompletableFuture()
                    .get(5, TimeUnit.SECONDS);
            assertTrue(offline.isEmpty(), "Offline network error must return empty cleanly");
        }
    }

    @Test
    void readQueriesCompleteWhileInstallDownloadBlocksMarketExecutor() throws Exception {
        final String baseId = "required.plugin";
        final String depId = "dev.turboism.dependent";
        installPluginJar(home, baseId, "1.5.0");
        final Path pluginsDir = Files.createDirectories(home.resolve("plugins"));
        Files.write(
                pluginsDir.resolve(depId + ".jar"),
                PluginManagementPackageFixture.detailedPluginJarBytes(depId, "1.0.0"));

        final byte[] jar = PluginManagementPackageFixture.pluginJarBytes("dev.market.blocked", "1.0.0");
        final Path source = Files.write(home.resolve("source-blocked.jar"), jar);
        final var prepared = (dev.turboism.distribution.LocalPluginJarPreparer.Prepared)
                new dev.turboism.distribution.LocalPluginJarPreparer().prepare(source, home.resolve("fixture-blocked"));
        final var artifact = new CatalogArtifact(
                "application/java-archive",
                "blocked.jar",
                "https://github.com/turboism/test/releases/download/v1/blocked.jar",
                prepared.value().jarSha256(),
                prepared.value().descriptorSha256(),
                jar.length);
        final var release = new CatalogRelease(
                "1.0.0",
                "stable",
                "active",
                Instant.now(),
                "workflow",
                List.of(),
                "[0.67.0,1.0.0)",
                false,
                List.of(),
                List.of("windows-x64"),
                List.of(),
                List.of(),
                "https://github.com/turboism/test/releases/tag/v1",
                Optional.empty(),
                artifact,
                false);
        final var plugin = new CatalogPlugin(
                "dev.market.blocked",
                "blocked",
                "Blocked Install",
                "Summary",
                "official",
                "Test",
                "MIT",
                "https://github.com/turboism/test",
                "https://github.com/turboism/test/issues",
                Map.of(),
                List.of(release));
        final PluginCatalog catalog = new PluginCatalog(
                PluginCatalog.FORMAT, 2, 7L, Instant.now(), "0".repeat(64), "test-key", List.of(plugin));

        final List<PluginInfo> installed = List.of(
                new PluginInfo(
                        baseId,
                        "Required Base",
                        "1.5.0",
                        "",
                        "ENABLED",
                        "ENABLED",
                        false,
                        Optional.empty(),
                        "core",
                        List.of()),
                new PluginInfo(
                        depId,
                        "Dependent",
                        "1.0.0",
                        "",
                        "ENABLED",
                        "ENABLED",
                        false,
                        Optional.empty(),
                        "workflow",
                        List.of()));

        final String markdown = "# Remote Blocked Test\n\nLoaded concurrently.";
        final CountDownLatch downloadEntered = new CountDownLatch(1);
        final CountDownLatch releaseDownload = new CountDownLatch(1);

        final PluginCatalogClient client = new PluginCatalogClient(
                PluginCatalogClient.CATALOG_URI,
                PluginCatalogClient.SIGNATURE_URI,
                java.time.Duration.ofSeconds(10),
                uri -> {
                    if (uri.toString().endsWith("/README.md")) {
                        return new java.net.HttpURLConnection(uri.toURL()) {
                            @Override
                            public void connect() {}

                            @Override
                            public void disconnect() {}

                            @Override
                            public boolean usingProxy() {
                                return false;
                            }

                            @Override
                            public int getResponseCode() {
                                return 200;
                            }

                            @Override
                            public java.io.InputStream getInputStream() {
                                return new java.io.ByteArrayInputStream(
                                        markdown.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                            }
                        };
                    }
                    return new java.net.HttpURLConnection(uri.toURL()) {
                        @Override
                        public void connect() {}

                        @Override
                        public void disconnect() {}

                        @Override
                        public boolean usingProxy() {
                            return false;
                        }

                        @Override
                        public int getResponseCode() {
                            return 200;
                        }

                        @Override
                        public long getContentLengthLong() {
                            return jar.length;
                        }

                        @Override
                        public java.io.InputStream getInputStream() {
                            downloadEntered.countDown();
                            try {
                                if (!releaseDownload.await(10, TimeUnit.SECONDS)) {
                                    throw new IllegalStateException("Download release timed out");
                                }
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                                throw new IllegalStateException(e);
                            }
                            return new java.io.ByteArrayInputStream(jar);
                        }
                    };
                });

        final PendingPluginOperations pending = new PendingPluginOperations(home);
        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, () -> installed);
                var market = new PluginMarketService(
                        home,
                        client,
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        pending,
                        mgmt,
                        Optional::empty,
                        dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                        ignored -> {},
                        offlineMetricsClient())) {
            try {
                final var installFuture =
                        market.installOrUpdate(plugin, release).toCompletableFuture();
                assertTrue(downloadEntered.await(5, TimeUnit.SECONDS), "Download did not enter blocking state");

                // All read-only queries must complete while marketExecutor is still blocked on the download.
                final long readStartNanos = System.nanoTime();
                final var readmeFuture = market.loadReadme(7L, "dev.market.blocked", "1.0.0", Locale.ENGLISH)
                        .toCompletableFuture();
                final var rollbackFuture =
                        market.checkRollbackDependents(baseId, "0.9.0").toCompletableFuture();
                final var snapshotFuture = market.snapshot(catalog).toCompletableFuture();

                final Optional<String> readme = readmeFuture.get(5, TimeUnit.SECONDS);
                final List<String> broken = rollbackFuture.get(5, TimeUnit.SECONDS);
                final PluginMarketService.MarketSnapshot snap = snapshotFuture.get(5, TimeUnit.SECONDS);
                final long readElapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - readStartNanos);

                assertFalse(
                        installFuture.isDone(),
                        "Read queries must complete before installOrUpdate is released (readElapsedMs="
                                + readElapsedMs
                                + ")");
                assertEquals(Optional.of(markdown), readme);
                assertEquals(1, broken.size());
                assertTrue(broken.get(0).contains("Dependent"));
                assertEquals(
                        StatusType.NOT_INSTALLED,
                        snap.statuses().get("dev.market.blocked").type());

                releaseDownload.countDown();
                final var installResult = installFuture.get(5, TimeUnit.SECONDS);
                assertTrue(installResult.accepted(), installResult.toString());
            } finally {
                releaseDownload.countDown();
                market.close();
                awaitMarketExecutorsTerminated(market);
            }
        }
    }

    private static final long EXECUTOR_TERMINATION_TIMEOUT_SECONDS = 5L;

    private static void awaitMarketExecutorsTerminated(final PluginMarketService market) throws Exception {
        for (final String fieldName : List.of("marketExecutor", "readExecutor", "metricsExecutor")) {
            final var field = PluginMarketService.class.getDeclaredField(fieldName);
            field.setAccessible(true);
            final ExecutorService executor = (ExecutorService) field.get(market);
            assertTrue(
                    executor.awaitTermination(EXECUTOR_TERMINATION_TIMEOUT_SECONDS, TimeUnit.SECONDS),
                    fieldName + " did not terminate before TempDir cleanup");
        }
    }

    @Test
    void closeDuringActiveDownloadWithConcurrentReadStillCancelsDownload() throws Exception {
        final byte[] jar = PluginManagementPackageFixture.pluginJarBytes("dev.market.concurrent.close", "1.0.0");
        final Path source = Files.write(home.resolve("source-concurrent-close.jar"), jar);
        final var prepared = (dev.turboism.distribution.LocalPluginJarPreparer.Prepared)
                new dev.turboism.distribution.LocalPluginJarPreparer()
                        .prepare(source, home.resolve("fixture-concurrent-close"));
        final var artifact = new CatalogArtifact(
                "application/java-archive",
                "test.jar",
                "https://github.com/turboism/test/releases/download/v1/test.jar",
                prepared.value().jarSha256(),
                prepared.value().descriptorSha256(),
                jar.length);
        final var release = new CatalogRelease(
                "1.0.0",
                "stable",
                "active",
                Instant.now(),
                "workflow",
                List.of(),
                "[0.67.0,1.0.0)",
                false,
                List.of(),
                List.of("windows-x64"),
                List.of(),
                List.of(),
                "https://github.com/turboism/test/releases/tag/v1",
                Optional.empty(),
                artifact,
                false);
        final var plugin = new CatalogPlugin(
                "dev.market.concurrent.close",
                "market",
                "Market Concurrent Close",
                "",
                "official",
                "Test",
                "MIT",
                "https://github.com/turboism/test",
                "https://github.com/turboism/test/issues",
                Map.of(),
                List.of(release));
        final PluginCatalog catalog = new PluginCatalog(
                PluginCatalog.FORMAT, 2, 1L, Instant.now(), "0".repeat(64), "test-key", List.of(plugin));

        final CountDownLatch downloadEntered = new CountDownLatch(1);
        final CountDownLatch downloadBlocked = new CountDownLatch(1);
        final PluginCatalogClient client = new PluginCatalogClient(
                PluginCatalogClient.CATALOG_URI,
                PluginCatalogClient.SIGNATURE_URI,
                java.time.Duration.ofSeconds(5),
                uri -> new java.net.HttpURLConnection(uri.toURL()) {
                    @Override
                    public void connect() {}

                    @Override
                    public void disconnect() {
                        downloadBlocked.countDown();
                    }

                    @Override
                    public boolean usingProxy() {
                        return false;
                    }

                    @Override
                    public int getResponseCode() {
                        return 200;
                    }

                    @Override
                    public long getContentLengthLong() {
                        return jar.length;
                    }

                    @Override
                    public java.io.InputStream getInputStream() {
                        return new java.io.InputStream() {
                            int pos = 0;

                            @Override
                            public int read() throws java.io.IOException {
                                if (pos == 0) {
                                    pos++;
                                    return jar[0];
                                }
                                downloadEntered.countDown();
                                try {
                                    downloadBlocked.await();
                                } catch (InterruptedException e) {
                                    Thread.currentThread().interrupt();
                                    throw new java.io.InterruptedIOException("Download interrupted");
                                }
                                throw new java.io.IOException("Stream closed");
                            }
                        };
                    }
                });

        final PendingPluginOperations pending = new PendingPluginOperations(home);
        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, List::of);
                var market = new PluginMarketService(
                        home,
                        client,
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        pending,
                        mgmt,
                        Optional::empty,
                        dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                        ignored -> {},
                        offlineMetricsClient())) {
            final DownloadControl control = new DownloadControl();
            try {
                final var installFuture = market.installOrUpdate(plugin, release, control, ignored -> {})
                        .toCompletableFuture();
                assertTrue(downloadEntered.await(5, TimeUnit.SECONDS));

                // Execute a concurrent read on readExecutor; it must NOT overwrite runningTask.
                final var snap = market.snapshot(catalog).toCompletableFuture().get(5, TimeUnit.SECONDS);
                assertNotNull(snap);

                // Close must still find and cancel the active download.
                market.close();

                final var result = installFuture.get(5, TimeUnit.SECONDS);
                assertEquals("PLUGIN_DOWNLOAD_CANCELLED", result.code());
                assertFalse(result.accepted());
                assertEquals(0, pending.operations().size());
            } finally {
                downloadBlocked.countDown();
            }
        }
    }

    @Test
    void boundedReadQueueRejectionAndCancellationWorkIndependently() throws Exception {
        final PendingPluginOperations pending = new PendingPluginOperations(home);
        final CountDownLatch readWorkersEntered = new CountDownLatch(2);
        final CountDownLatch releaseHold = new CountDownLatch(1);

        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, List::of);
                var market = new PluginMarketService(
                        home,
                        new PluginCatalogClient(),
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        pending,
                        mgmt,
                        Optional::empty,
                        dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                        dev.turboism.core.FrameworkBuildInfo.current().channel(),
                        ignored -> {},
                        1)) {

            final var readExecutorField = PluginMarketService.class.getDeclaredField("readExecutor");
            readExecutorField.setAccessible(true);
            final ExecutorService readExecutor = (ExecutorService) readExecutorField.get(market);

            try {
                for (int i = 0; i < 2; i++) {
                    readExecutor.execute(() -> {
                        readWorkersEntered.countDown();
                        try {
                            releaseHold.await();
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                    });
                }
                assertTrue(readWorkersEntered.await(5, TimeUnit.SECONDS));

                // First queued read fills the single readQueue slot.
                final var queuedRead = market.loadReadme("dev.read.one").toCompletableFuture();
                assertEquals(1, market.readQueueSize());
                assertFalse(queuedRead.isDone());

                // Second queued read overflows the bounded readQueue and fails deterministically.
                final var overflowRead = market.loadReadme("dev.read.two").toCompletableFuture();
                assertTrue(overflowRead.isDone());
                assertTrue(overflowRead.isCompletedExceptionally());
                final ExecutionException ex = assertThrows(ExecutionException.class, overflowRead::get);
                assertInstanceOf(RejectedExecutionException.class, ex.getCause());

                // Cancelling the queued read removes it from readQueue.
                assertTrue(queuedRead.cancel(true));
                assertTrue(queuedRead.isCancelled());
                assertEquals(0, market.readQueueSize());
            } finally {
                releaseHold.countDown();
            }
        }
    }

    @Test
    void resolveInstallPlanCollectsMissingTransitiveAndOutOfRangeDependenciesInTopologicalOrder() throws Exception {
        // B requires C; A (recent-project-board) requires B (recent-preview).
        final CatalogPlugin pluginC = createPluginWithDependencies("dev.turboism.plugin.dep-c", "1.0.0", List.of());
        final CatalogPlugin pluginB = createPluginWithDependencies(
                "dev.turboism.plugin.recent-preview",
                "1.2.0",
                List.of(requiredDep("dev.turboism.plugin.dep-c", "[1.0.0,2.0.0)")));
        final CatalogPlugin pluginA = createPluginWithDependencies(
                "dev.turboism.plugin.recent-project-board",
                "1.0.0",
                List.of(requiredDep("dev.turboism.plugin.recent-preview", "[1.0.0,2.0.0)")));

        final PluginCatalog catalog = new PluginCatalog(
                PluginCatalog.FORMAT,
                2,
                1L,
                Instant.now(),
                "0".repeat(64),
                "test-key",
                List.of(pluginA, pluginB, pluginC));

        final PendingPluginOperations pending = new PendingPluginOperations(home);
        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, List::of);
                var market = new PluginMarketService(
                        home,
                        new PluginCatalogClient(),
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        pending,
                        mgmt,
                        Optional::empty,
                        dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                        ignored -> {},
                        offlineMetricsClient())) {
            // Prime currentCatalog via snapshot()
            market.snapshot(catalog).toCompletableFuture().get(5, TimeUnit.SECONDS);

            // 1. All dependencies missing -> topological order [dep-c, recent-preview, recent-project-board]
            final PluginMarketService.InstallPlan plan = market.resolveInstallPlan(
                            pluginA, pluginA.releases().get(0))
                    .toCompletableFuture()
                    .get(5, TimeUnit.SECONDS);
            assertTrue(plan.resolved(), () -> "Expected resolved plan, got: " + plan.failureMessage());
            assertEquals(
                    List.of(
                            "dev.turboism.plugin.dep-c",
                            "dev.turboism.plugin.recent-preview",
                            "dev.turboism.plugin.recent-project-board"),
                    plan.steps().stream().map(s -> s.plugin().id()).toList());
            assertTrue(plan.steps().get(0).dependency());
            assertTrue(plan.steps().get(1).dependency());
            assertFalse(plan.steps().get(2).dependency());

            // 2. Install dep-c 1.0.0 (satisfied) and recent-preview 0.5.0 (out-of-range) locally
            installPluginJar(home, "dev.turboism.plugin.dep-c", "1.0.0");
            installPluginJar(home, "dev.turboism.plugin.recent-preview", "0.5.0");

            final PluginMarketService.InstallPlan upgradePlan = market.resolveInstallPlan(
                            pluginA, pluginA.releases().get(0))
                    .toCompletableFuture()
                    .get(5, TimeUnit.SECONDS);
            assertTrue(
                    upgradePlan.resolved(),
                    () -> "Expected resolved upgrade plan, got: " + upgradePlan.failureMessage());
            assertEquals(
                    List.of("dev.turboism.plugin.recent-preview", "dev.turboism.plugin.recent-project-board"),
                    upgradePlan.steps().stream().map(s -> s.plugin().id()).toList());
            assertEquals("1.2.0", upgradePlan.steps().get(0).release().version());
        }
    }

    @Test
    void resolveInstallPlanDetectsCircularAndUnresolvableDependenciesWithStructuredDetail() throws Exception {
        final CatalogPlugin cycleA = createPluginWithDependencies(
                "dev.cycle.a", "1.0.0", List.of(requiredDep("dev.cycle.b", "[1.0.0,2.0.0)")));
        final CatalogPlugin cycleB = createPluginWithDependencies(
                "dev.cycle.b", "1.0.0", List.of(requiredDep("dev.cycle.a", "[1.0.0,2.0.0)")));
        final CatalogPlugin missingDepPlugin = createPluginWithDependencies(
                "dev.missing.target", "1.0.0", List.of(requiredDep("dev.nonexistent.dep", "[1.0.0,2.0.0)")));
        final CatalogPlugin oldDep = createPluginWithDependencies("dev.old.dep", "1.0.0", List.of());
        final CatalogPlugin mismatchTarget = createPluginWithDependencies(
                "dev.mismatch.target", "1.0.0", List.of(requiredDep("dev.old.dep", "[2.0.0,3.0.0)")));

        final PluginCatalog catalog = new PluginCatalog(
                PluginCatalog.FORMAT,
                2,
                1L,
                Instant.now(),
                "0".repeat(64),
                "test-key",
                List.of(cycleA, cycleB, missingDepPlugin, oldDep, mismatchTarget));

        final PendingPluginOperations pending = new PendingPluginOperations(home);
        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, List::of);
                var market = new PluginMarketService(
                        home,
                        new PluginCatalogClient(),
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        pending,
                        mgmt,
                        Optional::empty,
                        dev.turboism.core.FrameworkBuildInfo.current().apiVersion(),
                        ignored -> {},
                        offlineMetricsClient())) {
            market.snapshot(catalog).toCompletableFuture().get(5, TimeUnit.SECONDS);

            final PluginMarketService.InstallPlan cyclePlan = market.resolveInstallPlan(
                            cycleA, cycleA.releases().get(0))
                    .toCompletableFuture()
                    .get(5, TimeUnit.SECONDS);
            assertFalse(cyclePlan.resolved());
            assertTrue(cyclePlan.failureDetail().isPresent());
            assertEquals(
                    "DEPENDENCY_CYCLE", cyclePlan.failureDetail().orElseThrow().code());
            assertEquals(
                    PluginReleaseCompatibility.Rejection.DEPENDENCY,
                    cyclePlan.failureDetail().orElseThrow().rejection());

            final PluginMarketService.InstallPlan missingPlan = market.resolveInstallPlan(
                            missingDepPlugin, missingDepPlugin.releases().get(0))
                    .toCompletableFuture()
                    .get(5, TimeUnit.SECONDS);
            assertFalse(missingPlan.resolved());
            assertTrue(missingPlan.failureDetail().isPresent());
            assertEquals(
                    "DEPENDENCY_MISSING",
                    missingPlan.failureDetail().orElseThrow().code());
            assertEquals(
                    Optional.of("dev.nonexistent.dep"),
                    missingPlan.failureDetail().orElseThrow().dependencyId());

            final PluginMarketService.InstallPlan mismatchPlan = market.resolveInstallPlan(
                            mismatchTarget, mismatchTarget.releases().get(0))
                    .toCompletableFuture()
                    .get(5, TimeUnit.SECONDS);
            assertFalse(mismatchPlan.resolved());
            assertTrue(mismatchPlan.failureDetail().isPresent());
            assertEquals(
                    "DEPENDENCY_VERSION_MISMATCH",
                    mismatchPlan.failureDetail().orElseThrow().code());
            assertEquals(
                    Optional.of("dev.old.dep"),
                    mismatchPlan.failureDetail().orElseThrow().dependencyId());
        }
    }

    @Test
    void loadChangelogRunsOffEdtCachesHitsNegativeCaches404AndSupportsCancellation() throws Exception {
        final AtomicInteger changelogRequests = new AtomicInteger();
        final AtomicInteger missingRequests = new AtomicInteger();
        final AtomicInteger flakyRequests = new AtomicInteger();
        final CountDownLatch blockerEntered = new CountDownLatch(1);
        final CountDownLatch releaseBlocker = new CountDownLatch(1);

        final PluginCatalogClient client = new PluginCatalogClient(
                PluginCatalogClient.CATALOG_URI,
                PluginCatalogClient.SIGNATURE_URI,
                java.time.Duration.ofSeconds(5),
                uri -> {
                    final String path = uri.getPath();
                    if (path.contains("/dev.market.hit/")) {
                        changelogRequests.incrementAndGet();
                        return new java.net.HttpURLConnection(uri.toURL()) {
                            public void connect() {}

                            public void disconnect() {}

                            public boolean usingProxy() {
                                return false;
                            }

                            public int getResponseCode() {
                                return 200;
                            }

                            public java.io.InputStream getInputStream() {
                                return new java.io.ByteArrayInputStream("## 2.0.0\n\n- Added dark mode."
                                        .getBytes(java.nio.charset.StandardCharsets.UTF_8));
                            }
                        };
                    }
                    if (path.contains("/dev.market.missing/")) {
                        missingRequests.incrementAndGet();
                        return new java.net.HttpURLConnection(uri.toURL()) {
                            public void connect() {}

                            public void disconnect() {}

                            public boolean usingProxy() {
                                return false;
                            }

                            public int getResponseCode() {
                                return 404;
                            }

                            public java.io.InputStream getErrorStream() {
                                return new java.io.ByteArrayInputStream(new byte[0]);
                            }
                        };
                    }
                    if (path.contains("/dev.market.flaky/")) {
                        if (flakyRequests.incrementAndGet() == 1) {
                            throw new java.io.IOException("transient network error");
                        }
                        return new java.net.HttpURLConnection(uri.toURL()) {
                            public void connect() {}

                            public void disconnect() {}

                            public boolean usingProxy() {
                                return false;
                            }

                            public int getResponseCode() {
                                return 200;
                            }

                            public java.io.InputStream getInputStream() {
                                return new java.io.ByteArrayInputStream(
                                        "## 1.0.1\n\n- Recovered.".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                            }
                        };
                    }
                    if (path.contains("/dev.market.slow/")) {
                        blockerEntered.countDown();
                        try {
                            releaseBlocker.await(5, TimeUnit.SECONDS);
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                        }
                    }
                    return new java.net.HttpURLConnection(uri.toURL()) {
                        public void connect() {}

                        public void disconnect() {}

                        public boolean usingProxy() {
                            return false;
                        }

                        public int getResponseCode() {
                            return 404;
                        }
                    };
                });

        try (var management = new RuntimePluginManagementService(home, Optional::empty, List::of);
                var market = new PluginMarketService(
                        home,
                        client,
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        management.pendingOperations(),
                        management,
                        Optional::empty,
                        dev.turboism.core.version.PluginVersion.parse("0.70.0"),
                        ignored -> {},
                        offlineMetricsClient())) {
            final Optional<String> first = market.loadChangelog(42L, "dev.market.hit", "2.0.0", Locale.ENGLISH)
                    .toCompletableFuture()
                    .get(5, TimeUnit.SECONDS);
            assertEquals(Optional.of("## 2.0.0\n\n- Added dark mode."), first);
            assertEquals(1, changelogRequests.get());

            // Second call must hit LRU cache without re-fetching.
            final Optional<String> second = market.loadChangelog(42L, "dev.market.hit", "2.0.0", Locale.ENGLISH)
                    .toCompletableFuture()
                    .get(5, TimeUnit.SECONDS);
            assertEquals(first, second);
            assertEquals(1, changelogRequests.get());

            // 404 must be negative-cached.
            assertTrue(market.loadChangelog(42L, "dev.market.missing", "1.0.0", Locale.ENGLISH)
                    .toCompletableFuture()
                    .get(5, TimeUnit.SECONDS)
                    .isEmpty());
            assertEquals(1, missingRequests.get());
            assertTrue(market.loadChangelog(42L, "dev.market.missing", "1.0.0", Locale.ENGLISH)
                    .toCompletableFuture()
                    .get(5, TimeUnit.SECONDS)
                    .isEmpty());
            assertEquals(1, missingRequests.get(), "404 changelog should be negative-cached");

            // Transient IO error must not be negative-cached.
            assertTrue(market.loadChangelog(42L, "dev.market.flaky", "1.0.1", Locale.ENGLISH)
                    .toCompletableFuture()
                    .get(5, TimeUnit.SECONDS)
                    .isEmpty());
            assertEquals(
                    Optional.of("## 1.0.1\n\n- Recovered."),
                    market.loadChangelog(42L, "dev.market.flaky", "1.0.1", Locale.ENGLISH)
                            .toCompletableFuture()
                            .get(5, TimeUnit.SECONDS));

            // Queued changelog request can be cancelled while read workers are busy.
            final var slow1 = market.loadChangelog(42L, "dev.market.slow", "1.0.0", Locale.ENGLISH)
                    .toCompletableFuture();
            final var slow2 = market.loadChangelog(42L, "dev.market.slow", "1.0.1", Locale.ENGLISH)
                    .toCompletableFuture();
            assertTrue(blockerEntered.await(5, TimeUnit.SECONDS));
            final var queued = market.loadChangelog(42L, "dev.market.queued", "1.0.0", Locale.ENGLISH)
                    .toCompletableFuture();
            assertTrue(queued.cancel(false));
            assertTrue(queued.isCancelled());
            releaseBlocker.countDown();
            slow1.get(5, TimeUnit.SECONDS);
            slow2.get(5, TimeUnit.SECONDS);
        }
    }

    private static PluginCatalog.CatalogDependency requiredDep(final String id, final String versionRange) {
        return new PluginCatalog.CatalogDependency(id, versionRange, "required", "before", Optional.empty());
    }

    private static CatalogPlugin createPluginWithDependencies(
            final String id, final String version, final List<PluginCatalog.CatalogDependency> dependencies) {
        final CatalogArtifact artifact = new CatalogArtifact(
                "application/java-archive",
                id + "-" + version + ".jar",
                "https://github.com/turboism/" + id + "/releases/download/v" + version + "/" + id + ".jar",
                "0".repeat(64),
                "1".repeat(64),
                1024L);
        final CatalogRelease release = new CatalogRelease(
                version,
                "stable",
                "active",
                Instant.now(),
                "workflow",
                List.of(),
                "[0.67.0,1.0.0)",
                false,
                List.of(),
                List.of("windows-x64", "linux-x64", "macos-arm64"),
                dependencies,
                List.of(),
                "https://github.com/turboism/" + id + "/releases/tag/v" + version,
                Optional.empty(),
                artifact,
                false);
        return new CatalogPlugin(
                id,
                id,
                id,
                "Summary for " + id,
                "official",
                "Turboism",
                "MIT",
                "https://github.com/turboism/" + id,
                "https://github.com/turboism/" + id + "/issues",
                Map.of(),
                List.of(release));
    }
}
