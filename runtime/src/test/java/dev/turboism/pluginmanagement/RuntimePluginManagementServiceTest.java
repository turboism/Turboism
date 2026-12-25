package dev.turboism.pluginmanagement;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.config.RuntimeConfigRepository;
import dev.turboism.core.FrameworkBuildInfo;
import dev.turboism.internal.core.CorePluginManagement;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RuntimePluginManagementServiceTest {
    @TempDir
    Path home;

    @Test
    void coreListAndDetailsFollowThePackagedFrameworkVersion() {
        final RuntimePluginManagementService service = service(Optional::empty);
        final CorePluginManagement.PluginInfo core = service.plugins().stream()
                .filter(plugin -> plugin.id().equals(CorePluginManagement.CORE_PLUGIN_ID))
                .findFirst()
                .orElseThrow();
        assertEquals(FrameworkBuildInfo.current().version(), core.version());
        assertEquals(
                core.version(),
                service.details(CorePluginManagement.CORE_PLUGIN_ID)
                        .orElseThrow()
                        .plugin()
                        .version());
    }

    @Test
    void coreCannotBeDisabledOrUninstalled() {
        final RuntimePluginManagementService service = service(Optional::empty);
        assertFalse(
                service.setEnabled(CorePluginManagement.CORE_PLUGIN_ID, false).accepted());
        assertFalse(service.uninstall(CorePluginManagement.CORE_PLUGIN_ID).accepted());
        assertTrue(service.plugins().stream()
                .filter(CorePluginManagement.PluginInfo::core)
                .allMatch(plugin -> plugin.desiredState().equals("ENABLED")));
    }

    @Test
    void installIsStagedAndAppliedOnlyBeforeNextDiscovery() throws Exception {
        final Path source = home.resolve("sample.jar");
        Files.write(source, PluginManagementPackageFixture.pluginJarBytes("example.plugin", "1.0.0"));
        final RuntimePluginManagementService service = service(() -> Optional.of(source));

        final var installed = service.install();
        assertTrue(installed.accepted(), installed.message());
        assertFalse(Files.exists(home.resolve("plugins/example.plugin.jar")));
        assertTrue(service.plugins().stream()
                .anyMatch(plugin -> plugin.id().equals("example.plugin")
                        && plugin.pendingOperation().orElse("").equals("INSTALL")));

        final var applied = RuntimePluginManagementService.applyPending(home);
        assertTrue(applied.applied(), applied.code());
        assertTrue(Files.isRegularFile(home.resolve("plugins/example.plugin.jar")));
    }

    @Test
    void rejectsLegacyDistributionPackageAndInvalidJar() throws Exception {
        final Path legacy = home.resolve("legacy.tplugin");
        Files.write(legacy, PluginManagementPackageFixture.packageBytes("example.plugin", "1.0.0"));
        final var legacyResult = service(() -> Optional.of(legacy)).install();

        final Path invalid = home.resolve("invalid.jar");
        Files.writeString(invalid, "not-a-jar");
        final var invalidResult = service(() -> Optional.of(invalid)).install();

        assertFalse(legacyResult.accepted());
        assertFalse(invalidResult.accepted());
        assertFalse(Files.exists(home.resolve("state/runtime/plugin-management/pending.json")));
        assertFalse(Files.exists(home.resolve("plugins/example.plugin.jar")));
    }

    @Test
    void disableEnablePreservesCurrentArtifactAndUsesCanonicalConfig() throws Exception {
        installNow("example.plugin", "1.0.0");
        final byte[] before = Files.readAllBytes(home.resolve("plugins/example.plugin.jar"));
        final RuntimePluginManagementService service = service(Optional::empty);

        assertTrue(service.setEnabled("example.plugin", false).accepted());
        assertTrue(new RuntimeConfigRepository(home, ignored -> {})
                .disabledPlugins()
                .contains("example.plugin"));
        assertArrayEquals(before, Files.readAllBytes(home.resolve("plugins/example.plugin.jar")));
        assertTrue(service.setEnabled("example.plugin", true).accepted());
        assertFalse(new RuntimeConfigRepository(home, ignored -> {})
                .disabledPlugins()
                .contains("example.plugin"));
    }

    @Test
    void disableAllAtomicallyDisablesThirdPartyPluginsAndKeepsCoreEnabled() throws Exception {
        installNow("example.alpha", "1.0.0");
        installNow("example.beta", "1.0.0");
        final RuntimePluginManagementService service = service(Optional::empty);

        final var first = service.disableAll();
        assertTrue(first.accepted(), first.message());
        assertEquals("PLUGIN_DISABLE_ALL_APPLIED", first.code());
        final var disabled = new RuntimeConfigRepository(home, ignored -> {}).disabledPlugins();
        assertTrue(disabled.contains("example.alpha"));
        assertTrue(disabled.contains("example.beta"));
        assertFalse(disabled.contains(CorePluginManagement.CORE_PLUGIN_ID));
        assertTrue(service.plugins().stream()
                .filter(CorePluginManagement.PluginInfo::core)
                .allMatch(plugin -> plugin.desiredState().equals("ENABLED")));

        final var second = service.disableAll();
        assertTrue(second.accepted(), second.message());
        assertEquals("PLUGIN_DISABLE_ALL_NONE", second.code());
    }

    @Test
    void uninstallIsPendingAndDoesNotDeleteLoadedJar() throws Exception {
        installNow("example.plugin", "1.0.0");
        final RuntimePluginManagementService service = service(Optional::empty);
        assertTrue(service.uninstall("example.plugin").accepted());
        assertTrue(Files.exists(home.resolve("plugins/example.plugin.jar")));
        assertTrue(RuntimePluginManagementService.applyPending(home).applied());
        assertFalse(Files.exists(home.resolve("plugins/example.plugin.jar")));
    }

    @Test
    void repeatedInstallAndUninstallReplaceTheSamePendingIntent() throws Exception {
        installNow("example.plugin", "1.0.0");
        final Path update = home.resolve("update.jar");
        Files.write(update, PluginManagementPackageFixture.pluginJarBytes("example.plugin", "2.0.0"));
        final RuntimePluginManagementService service = service(() -> Optional.of(update));

        assertEquals("PLUGIN_INSTALL_PENDING", service.install().code());
        assertEquals("PLUGIN_INSTALL_PENDING", service.install().code());
        assertEquals(
                1,
                service.plugins().stream()
                        .filter(plugin -> plugin.id().equals("example.plugin")
                                && plugin.pendingOperation().orElse("").equals("INSTALL"))
                        .count());

        assertEquals(
                "PLUGIN_UNINSTALL_PENDING", service.uninstall("example.plugin").code());
        assertEquals(
                "PLUGIN_UNINSTALL_PENDING", service.uninstall("example.plugin").code());
        assertEquals(
                1,
                service.plugins().stream()
                        .filter(plugin -> plugin.id().equals("example.plugin")
                                && plugin.pendingOperation().orElse("").equals("UNINSTALL"))
                        .count());
    }

    @Test
    void rejectsReservedCorePackage() throws Exception {
        final Path source = home.resolve("core.jar");
        Files.write(
                source, PluginManagementPackageFixture.pluginJarBytes(CorePluginManagement.CORE_PLUGIN_ID, "1.0.0"));
        final var result = service(() -> Optional.of(source)).install();
        assertFalse(result.accepted());
        assertEquals("PLUGIN_RESERVED_ID", result.code());
    }

    @Test
    void failedInstalledPluginReportsFailureStateInsteadOfDiscovered() throws Exception {
        installNow("example.failed-code", "1.0.0");
        installNow("example.failed-detail", "1.0.0");
        installNow("example.unloaded", "1.0.0");
        final RuntimePluginManagementService service = service(Optional::empty);
        service.bindLoadFailureCodes(() -> java.util.Map.of("example.failed-code", "ENABLE_FAILED"));
        service.bindLoadFailures(() -> java.util.Map.of("example.failed-detail", "schema registration failed"));

        final java.util.Map<String, String> states = service.plugins().stream()
                .collect(java.util.stream.Collectors.toMap(
                        CorePluginManagement.PluginInfo::id, CorePluginManagement.PluginInfo::effectiveState));

        assertEquals("ENABLE_FAILED", states.get("example.failed-code"));
        assertEquals("LOAD_FAILED", states.get("example.failed-detail"));
        assertEquals("DISCOVERED", states.get("example.unloaded"));
    }

    @Test
    void invalidCanonicalConfigFailsClosed() throws Exception {
        Files.writeString(home.resolve("config.json"), "{}");
        final RuntimePluginManagementService service = service(Optional::empty);
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, service::plugins);
    }

    @Test
    void pluginsDoesNotBlockDuringConcurrentInstallPythonZip() throws Exception {
        for (int i = 0; i < 20; i++) {
            installNow(String.format("example.concurrent-%02d", i), "1.0.0");
        }
        final Path zipFile = createPythonPluginZip("example.concurrent.py", "1.0.0");
        final RuntimePluginManagementService service = service(Optional::empty);
        try {
            // Warm summary cache first.
            assertTrue(service.plugins().size() >= 20);

            final java.util.concurrent.CountDownLatch installEntered = new java.util.concurrent.CountDownLatch(1);
            final java.util.concurrent.CountDownLatch releaseInstall = new java.util.concurrent.CountDownLatch(1);
            service.beforePythonZipInstall = () -> {
                installEntered.countDown();
                try {
                    assertTrue(releaseInstall.await(5, java.util.concurrent.TimeUnit.SECONDS));
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            };

            final java.util.concurrent.ExecutorService bg = java.util.concurrent.Executors.newSingleThreadExecutor();
            try {
                final var installFuture = bg.submit(() -> service.installPythonZip(zipFile));
                assertTrue(
                        installEntered.await(5, java.util.concurrent.TimeUnit.SECONDS),
                        "installPythonZip must enter its critical section");

                final long startNanos = System.nanoTime();
                final var listed = service.plugins();
                final long elapsedMs =
                        java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
                assertTrue(listed.size() >= 20);
                assertTrue(
                        elapsedMs < 20L,
                        "plugins() must not block on concurrent installPythonZip (elapsedMs=" + elapsedMs + ")");

                releaseInstall.countDown();
                assertTrue(installFuture
                        .get(5, java.util.concurrent.TimeUnit.SECONDS)
                        .accepted());
            } finally {
                releaseInstall.countDown();
                bg.shutdownNow();
            }
        } finally {
            service.close();
        }
    }

    @Test
    void uninstallAndMarketZipCommitSerializeWithoutDeadlock() throws Exception {
        final int iterations = 25;
        for (int i = 0; i < iterations; i++) {
            installNow("example.uninstall-" + i, "1.0.0");
        }
        final Path zipFile = createPythonPluginZip("example.market.py", "1.0.0");
        final RuntimePluginManagementService service = service(Optional::empty);
        final java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            for (int i = 0; i < iterations; i++) {
                final String targetId = "example.uninstall-" + i;
                final java.util.concurrent.CyclicBarrier start = new java.util.concurrent.CyclicBarrier(2);
                final var marketCommit = pool.submit(() -> {
                    start.await(5, java.util.concurrent.TimeUnit.SECONDS);
                    synchronized (PluginUpdateGate.rootLock(home)) {
                        return service.installPythonZip(zipFile);
                    }
                });
                final var uninstall = pool.submit(() -> {
                    start.await(5, java.util.concurrent.TimeUnit.SECONDS);
                    return service.uninstall(targetId);
                });
                assertTrue(marketCommit
                        .get(5, java.util.concurrent.TimeUnit.SECONDS)
                        .accepted());
                assertTrue(
                        uninstall.get(5, java.util.concurrent.TimeUnit.SECONDS).accepted());
            }
        } finally {
            pool.shutdownNow();
            service.close();
        }
    }

    @Test
    void installedPathsReusesCacheAcrossSetEnabledAndDetails() throws Exception {
        for (int i = 0; i < 20; i++) {
            installNow(String.format("example.cached-%02d", i), "1.0.0");
        }
        final RuntimePluginManagementService service = service(Optional::empty);
        try {
            // Warm summary cache across all 20 JARs.
            assertTrue(service.plugins().size() >= 20);

            final long beforeDisable = PluginArchiveMetadata.jarOpenCount();
            assertTrue(service.setEnabled("example.cached-00", false).accepted());
            assertTrue(service.setEnabled("example.cached-00", true).accepted());
            final long setEnabledOpens = PluginArchiveMetadata.jarOpenCount() - beforeDisable;
            assertEquals(
                    0L, setEnabledOpens, "setEnabled() must reuse cached archive summaries without reopening JARs");

            final long beforeDetails = PluginArchiveMetadata.jarOpenCount();
            assertTrue(service.details("example.cached-00").isPresent());
            final long detailsOpens = PluginArchiveMetadata.jarOpenCount() - beforeDetails;
            assertEquals(
                    1L,
                    detailsOpens,
                    "details() must only open the target plugin JAR and perform zero opens inside installedPaths()");
        } finally {
            service.close();
        }
    }

    private Path createPythonPluginZip(final String id, final String version) throws Exception {
        final Path zipFile = home.resolve(id + ".zip");
        try (java.util.zip.ZipOutputStream zos = new java.util.zip.ZipOutputStream(
                Files.newOutputStream(zipFile), java.nio.charset.StandardCharsets.UTF_8)) {
            zos.putNextEntry(new java.util.zip.ZipEntry(id + "/plugin.json"));
            zos.write(("""
                    {
                      "schemaVersion": 2,
                      "id": "%s",
                      "name": "%s",
                      "version": "%s",
                      "language": "py",
                      "entry": "main.py",
                      "permissions": ["turboism.cubism.model.read"]
                    }
                    """.formatted(id, id, version)).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.putNextEntry(new java.util.zip.ZipEntry(id + "/main.py"));
            zos.write("def init(ctx): pass\ndef enable(): pass\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        return zipFile;
    }

    private void installNow(final String id, final String version) throws Exception {
        final Path source = home.resolve(id + ".jar");
        Files.write(source, PluginManagementPackageFixture.pluginJarBytes(id, version));
        assertTrue(service(() -> Optional.of(source)).install().accepted());
        assertTrue(RuntimePluginManagementService.applyPending(home).applied());
    }

    private RuntimePluginManagementService service(final java.util.function.Supplier<Optional<Path>> chooser) {
        return new RuntimePluginManagementService(home, chooser, List::of);
    }
}
