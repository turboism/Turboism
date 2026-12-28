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
    void setEnabledBatchUpdatesSubsetAtomicallyFiltersCoreAndReportsPartialMissing() throws Exception {
        installNow("example.alpha", "1.0.0");
        installNow("example.beta", "1.0.0");
        installNow("example.gamma", "1.0.0");
        final RuntimePluginManagementService service = service(Optional::empty);

        // Empty and core-only selections are rejected.
        assertEquals(
                "PLUGIN_BATCH_EMPTY", service.setEnabledBatch(List.of(), false).code());
        assertEquals(
                "PLUGIN_CORE_PROTECTED",
                service.setEnabledBatch(List.of(CorePluginManagement.CORE_PLUGIN_ID), false)
                        .code());

        // Mixed selection with core plugin silently ignores core and disables only the selected subset.
        final var disabled = service.setEnabledBatch(
                List.of(CorePluginManagement.CORE_PLUGIN_ID, "example.alpha", "example.beta"), false);
        assertTrue(disabled.accepted(), disabled.message());
        assertEquals("PLUGIN_BATCH_DISABLE_PENDING", disabled.code());
        assertTrue(disabled.message().contains("2 pending restart"), disabled.message());
        final var disabledSet = new RuntimeConfigRepository(home, ignored -> {}).disabledPlugins();
        assertTrue(disabledSet.contains("example.alpha"));
        assertTrue(disabledSet.contains("example.beta"));
        assertFalse(disabledSet.contains("example.gamma"));
        assertFalse(disabledSet.contains(CorePluginManagement.CORE_PLUGIN_ID));

        // Partial selection with one installed and one missing plugin updates installed and reports partial.
        final var reenabled = service.setEnabledBatch(List.of("example.alpha", "example.missing"), true);
        assertTrue(reenabled.accepted(), reenabled.message());
        assertEquals("PLUGIN_BATCH_ENABLE_PARTIAL", reenabled.code());
        assertTrue(reenabled.message().contains("1 pending restart"), reenabled.message());
        assertTrue(reenabled.message().contains("1 failed"), reenabled.message());
        final var afterEnable = new RuntimeConfigRepository(home, ignored -> {}).disabledPlugins();
        assertFalse(afterEnable.contains("example.alpha"));
        assertTrue(afterEnable.contains("example.beta"));
    }

    @Test
    void uninstallBatchStagesSubsetFiltersCoreAndReportsPartialMissing() throws Exception {
        installNow("example.alpha", "1.0.0");
        installNow("example.beta", "1.0.0");
        installNow("example.gamma", "1.0.0");
        final RuntimePluginManagementService service = service(Optional::empty);

        assertEquals("PLUGIN_BATCH_EMPTY", service.uninstallBatch(List.of()).code());
        assertEquals(
                "PLUGIN_CORE_PROTECTED",
                service.uninstallBatch(List.of(CorePluginManagement.CORE_PLUGIN_ID))
                        .code());

        final var result = service.uninstallBatch(
                List.of(CorePluginManagement.CORE_PLUGIN_ID, "example.alpha", "example.beta", "example.missing"));
        assertTrue(result.accepted(), result.message());
        assertEquals("PLUGIN_BATCH_UNINSTALL_PARTIAL", result.code());
        assertTrue(result.message().contains("2 pending restart"), result.message());
        assertTrue(result.message().contains("1 failed"), result.message());

        assertTrue(RuntimePluginManagementService.applyPending(home).applied());
        assertFalse(Files.exists(home.resolve("plugins/example.alpha.jar")));
        assertFalse(Files.exists(home.resolve("plugins/example.beta.jar")));
        assertTrue(Files.exists(home.resolve("plugins/example.gamma.jar")));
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

    @Test
    void localJarPreflightRejectsIncompatibleApiAndMissingOrIncompatibleLocalDependencies() throws Exception {
        final Path badApiJar = home.resolve("bad-api.jar");
        Files.write(badApiJar, customPluginJarBytes("example.bad-api", "1.0.0", "[99.0.0,100.0.0)", false, List.of()));
        final Path missingDepJar = home.resolve("missing-dep.jar");
        Files.write(
                missingDepJar,
                customPluginJarBytes(
                        "example.missing-dep",
                        "1.0.0",
                        "[0.67.0,1.0.0)",
                        false,
                        List.of("{\"id\":\"example.dep\",\"type\":\"required\",\"version\":\"[1.0.0,2.0.0)\"}")));

        try (var service = service(Optional::empty)) {
            final var apiResult = installPathSync(service, badApiJar);
            assertFalse(apiResult.accepted());
            assertEquals("TURBOISM_API_INCOMPATIBLE", apiResult.code());

            final var missingResult = installPathSync(service, missingDepJar);
            assertFalse(missingResult.accepted());
            assertEquals("PLUGIN_DEPENDENCY_MISSING", missingResult.code());

            // Install example.dep 0.5.0 (below required [1.0.0,2.0.0))
            installNow("example.dep", "0.5.0");
            final var incompatibleDepResult = installPathSync(service, missingDepJar);
            assertFalse(incompatibleDepResult.accepted());
            assertEquals("PLUGIN_DEPENDENCY_INCOMPATIBLE", incompatibleDepResult.code());

            // Staging and pending must remain completely clean after rejected preflight
            assertTrue(service.pendingChanges().changes().isEmpty());
            assertFalse(Files.exists(home.resolve("plugins/example.bad-api.jar")));
            assertFalse(Files.exists(home.resolve("plugins/example.missing-dep.jar")));
        }
    }

    @Test
    void localJarInstallHotLoadsAndHotReplacesEligiblePluginAndFallsBackToPendingWhenNotHotReloadable()
            throws Exception {
        final Path v1 = home.resolve("hot-v1.jar");
        final Path v2 = home.resolve("hot-v2.jar");
        final Path nonHot = home.resolve("non-hot.jar");
        writeCompiledPluginJar(v1, "example.hot", "0.1.0", true);
        writeCompiledPluginJar(v2, "example.hot", "0.2.0", true);
        writeCompiledPluginJar(nonHot, "example.cold", "0.1.0", false);

        final var scheduler = new dev.turboism.core.runtime.RuntimeScheduler(
                new dev.turboism.core.runtime.DefaultWorkBudgetPolicy(),
                new dev.turboism.core.runtime.work.PluginWorkExecutorRegistry(
                        1, 16, ignored -> {}, java.time.Clock.systemUTC()),
                ignored -> {});
        final var host = new dev.turboism.adapter.host.HostSession(Optional::empty);
        final var log = new dev.turboism.kernel.KernelLog(home.resolve("logs/turboism.log"));
        try (var runtime = new dev.turboism.kernel.LocalPluginRuntime(
                        home, scheduler, host.adapterAccess(), log, (dev.turboism.internal.core.ShellAdmission) null);
                var service = service(Optional::empty)) {
            runtime.loadAll();
            final var coordinator = runtime.hotReloadCoordinator();
            service.bindHotReloadCoordinator(coordinator);

            // 1. Fresh hot-reloadable JAR -> hot-loads directly
            final var first = installPathSync(service, v1);
            assertTrue(first.accepted(), first.message());
            assertEquals("PLUGIN_HOT_APPLIED", first.code());
            assertTrue(coordinator.isLoaded("example.hot"));
            assertEquals(
                    "0.1.0",
                    runtime.loadedPlugins().stream()
                            .filter(p -> "example.hot".equals(p.id()))
                            .findFirst()
                            .orElseThrow()
                            .version());
            assertTrue(service.pendingChanges().changes().isEmpty());

            // 2. Updated hot-reloadable JAR -> hot-replaces directly
            final var second = installPathSync(service, v2);
            assertTrue(second.accepted(), second.message());
            assertEquals("PLUGIN_HOT_APPLIED", second.code());
            assertEquals(
                    "0.2.0",
                    runtime.loadedPlugins().stream()
                            .filter(p -> "example.hot".equals(p.id()))
                            .findFirst()
                            .orElseThrow()
                            .version());
            assertTrue(service.pendingChanges().changes().isEmpty());

            // 3. Non-hot-reloadable JAR -> falls back to pending staging
            final var cold = installPathSync(service, nonHot);
            assertTrue(cold.accepted(), cold.message());
            assertEquals("PLUGIN_INSTALL_PENDING", cold.code());
            assertFalse(coordinator.isLoaded("example.cold"));
            assertEquals(1, service.pendingChanges().changes().size());
        }
    }

    @Test
    void requestInstallPathsHandlesMultiplePackagesAndRejectsUnsupportedFormat() throws Exception {
        final Path badFile = home.resolve("notes.txt");
        Files.writeString(badFile, "not a plugin");
        final Path depJar = home.resolve("dep.jar");
        Files.write(depJar, customPluginJarBytes("example.batch.dep", "1.0.0", "[0.67.0,1.0.0)", false, List.of()));
        final Path mainJar = home.resolve("main.jar");
        Files.write(
                mainJar,
                customPluginJarBytes(
                        "example.batch.main",
                        "1.0.0",
                        "[0.67.0,1.0.0)",
                        false,
                        List.of("{\"id\":\"example.batch.dep\",\"type\":\"required\",\"version\":\"[1.0.0,2.0.0)\"}")));

        try (var service = service(Optional::empty)) {
            final var badResult = installPathsSync(service, List.of(badFile));
            assertFalse(badResult.accepted());
            assertEquals("PLUGIN_UNSUPPORTED_PACKAGE_FORMAT", badResult.code());

            final var batchResult = installPathsSync(service, List.of(depJar, mainJar));
            assertTrue(batchResult.accepted(), batchResult.message());
            assertEquals(2, service.pendingChanges().changes().size());
        }
    }

    private static CorePluginManagement.OperationResult installPathSync(
            final RuntimePluginManagementService service, final Path path) throws Exception {
        final var future = new java.util.concurrent.CompletableFuture<CorePluginManagement.OperationResult>();
        service.requestInstallPath(path, future::complete);
        return future.get(10, java.util.concurrent.TimeUnit.SECONDS);
    }

    private static CorePluginManagement.OperationResult installPathsSync(
            final RuntimePluginManagementService service, final List<Path> paths) throws Exception {
        final var future = new java.util.concurrent.CompletableFuture<CorePluginManagement.OperationResult>();
        service.requestInstallPaths(paths, future::complete);
        return future.get(10, java.util.concurrent.TimeUnit.SECONDS);
    }

    private static byte[] customPluginJarBytes(
            final String id,
            final String version,
            final String turboismApi,
            final boolean hotReload,
            final List<String> dependencyJsonObjects)
            throws Exception {
        final String entrypoint = "example.Plugin";
        final String deps = String.join(",", dependencyJsonObjects);
        final String descriptor = "{\"format\":\"turboism.plugin.meta\",\"schemaVersion\":3,\"id\":\"" + id
                + "\",\"name\":\"Example\",\"version\":\"" + version + "\",\"description\":\"Example\","
                + "\"entrypoints\":[\"" + entrypoint + "\"],\"turboismApi\":\"" + turboismApi + "\","
                + "\"authors\":[{\"name\":\"Test\"}],\"license\":\"MIT\",\"website\":\"https://example.test\",\"resources\":[],"
                + "\"i18n\":{\"baseName\":\"META-INF/turboism/i18n/messages\",\"locales\":[]},"
                + "\"dependencies\":[" + deps + "],\"permissions\":[],\"capabilities\":[],"
                + "\"environment\":{\"requiresCubism\":false,\"ui\":\"none\"},"
                + "\"lifecycle\":{\"hotReload\":" + hotReload + "},"
                + "\"category\":\"development\",\"tags\":[\"test\"]}";
        final var output = new java.io.ByteArrayOutputStream();
        try (var jar = new java.util.jar.JarOutputStream(output)) {
            jar.putNextEntry(new java.util.zip.ZipEntry("META-INF/turboism/plugin.json"));
            jar.write(descriptor.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            jar.closeEntry();
            jar.putNextEntry(new java.util.zip.ZipEntry("META-INF/turboism/i18n/messages.properties"));
            jar.write("plugin.name=Example\nplugin.description=Example\n"
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            jar.closeEntry();
            jar.putNextEntry(new java.util.zip.ZipEntry(entrypoint.replace('.', '/') + ".class"));
            jar.write(new byte[] {0});
            jar.closeEntry();
        }
        return output.toByteArray();
    }

    private void writeCompiledPluginJar(
            final Path target, final String id, final String version, final boolean hotReload) throws Exception {
        final Path compileRoot = Files.createTempDirectory(home, "compile-");
        final Path srcFile = compileRoot.resolve("dev/example/localhot/TestEntrypoint.java");
        Files.createDirectories(srcFile.getParent());
        Files.writeString(srcFile, """
                package dev.example.localhot;
                import dev.turboism.sdk.plugin.*;
                public final class TestEntrypoint implements TurboismPlugin {}
                """);
        final javax.tools.JavaCompiler compiler = javax.tools.ToolProvider.getSystemJavaCompiler();
        assertTrue(compiler != null, "JDK compiler required for hot-reload test");
        final int rc = compiler.run(
                null,
                null,
                null,
                "-classpath",
                System.getProperty("java.class.path"),
                "-d",
                compileRoot.toString(),
                srcFile.toString());
        assertEquals(0, rc, "Failed to compile test plugin entrypoint");
        final byte[] classBytes = Files.readAllBytes(compileRoot.resolve("dev/example/localhot/TestEntrypoint.class"));
        final String descriptor = "{\"format\":\"turboism.plugin.meta\",\"schemaVersion\":3,\"id\":\"" + id
                + "\",\"name\":\"Hot Test\",\"version\":\"" + version + "\",\"description\":\"Hot test\","
                + "\"entrypoints\":[\"dev.example.localhot.TestEntrypoint\"],\"turboismApi\":\"[0.67.0,1.0.0)\","
                + "\"authors\":[{\"name\":\"Test\"}],\"license\":\"MIT\",\"website\":\"https://example.test\",\"resources\":[],"
                + "\"i18n\":{\"baseName\":\"META-INF/turboism/i18n/messages\",\"locales\":[]},"
                + "\"dependencies\":[],\"permissions\":[],\"capabilities\":[],"
                + "\"environment\":{\"requiresCubism\":false,\"ui\":\"none\"},"
                + "\"lifecycle\":{\"hotReload\":" + hotReload + "},"
                + "\"category\":\"development\",\"tags\":[\"test\"]}";
        try (var jar = new java.util.jar.JarOutputStream(Files.newOutputStream(target))) {
            jar.putNextEntry(new java.util.zip.ZipEntry("META-INF/turboism/plugin.json"));
            jar.write(descriptor.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            jar.closeEntry();
            jar.putNextEntry(new java.util.zip.ZipEntry("META-INF/turboism/i18n/messages.properties"));
            jar.write("plugin.name=Hot Test\nplugin.description=Hot test\n"
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            jar.closeEntry();
            jar.putNextEntry(new java.util.zip.ZipEntry("dev/example/localhot/TestEntrypoint.class"));
            jar.write(classBytes);
            jar.closeEntry();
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

    @Test
    void resetQuarantinedEventRoutesValidatesAndDelegatesToBoundResetter() {
        final RuntimePluginManagementService service = service(Optional::empty);

        // Blank id is rejected before touching the resetter.
        final var blank = service.resetQuarantinedEventRoutes("   ");
        assertFalse(blank.accepted());
        assertEquals("PLUGIN_ID_INVALID", blank.code());

        // Unbound resetter reports unavailable.
        final var unavailable = service.resetQuarantinedEventRoutes("example.plugin");
        assertFalse(unavailable.accepted());
        assertEquals("PLUGIN_OPERATION_UNAVAILABLE", unavailable.code());

        // Bound resetter delegates and translates < 0 vs >= 0 outcomes.
        service.bindQuarantinedEventRouteResetter(id -> id.equals("loaded.plugin") ? 2 : -1);

        final var notLoaded = service.resetQuarantinedEventRoutes("missing.plugin");
        assertFalse(notLoaded.accepted());
        assertEquals("PLUGIN_NOT_LOADED", notLoaded.code());

        final var restored = service.resetQuarantinedEventRoutes(" loaded.plugin ");
        assertTrue(restored.accepted(), restored.message());
        assertEquals("PLUGIN_EVENT_ROUTES_RESTORED", restored.code());
        assertTrue(restored.message().contains("2"), restored.message());
    }

    @Test
    void setEnabledBatchContainsHotReloadExceptionAndContinuesBatch() throws Exception {
        installNow("example.alpha", "1.0.0");
        installNow("example.beta", "1.0.0");
        final RuntimePluginManagementService service = service(Optional::empty);
        final java.util.Set<String> loaded = new java.util.HashSet<>(List.of("example.alpha", "example.beta"));
        final List<String> unloaded = new java.util.ArrayList<>();
        final List<Path> hotLoaded = new java.util.ArrayList<>();
        service.bindHotReloadCoordinator(new dev.turboism.core.plugin.PluginHotReloadPort() {
            @Override
            public void clearCrashFault(final String pluginId) {}

            @Override
            public boolean isHotReloadSafe(final Path artifactPath) {
                return true;
            }

            @Override
            public boolean isLoaded(final String pluginId) {
                return loaded.contains(pluginId);
            }

            @Override
            public HotReloadResult hotLoad(final Path artifactPath) {
                if (artifactPath.getFileName().toString().contains("alpha")) {
                    throw new IllegalStateException("simulated hot-load crash");
                }
                hotLoaded.add(artifactPath);
                loaded.add("example.beta");
                return HotReloadResult.success();
            }

            @Override
            public HotReloadResult hotUnload(final String pluginId) {
                if ("example.alpha".equals(pluginId)) {
                    throw new IllegalStateException("simulated hot-unload crash");
                }
                unloaded.add(pluginId);
                loaded.remove(pluginId);
                return HotReloadResult.success();
            }

            @Override
            public HotReloadResult hotReplace(
                    final String pluginId, final Path stagedArtifact, final Path installedTarget) {
                return HotReloadResult.rejected("UNSUPPORTED", "not used");
            }
        });

        final var disableResult = service.setEnabledBatch(List.of("example.alpha", "example.beta"), false);
        assertTrue(disableResult.accepted(), disableResult.message());
        assertEquals("PLUGIN_BATCH_DISABLE_PENDING", disableResult.code());
        assertEquals(List.of("example.beta"), unloaded);
        assertTrue(new dev.turboism.config.RuntimeConfigRepository(home, ignored -> {})
                .disabledPlugins()
                .containsAll(List.of("example.alpha", "example.beta")));

        loaded.remove("example.alpha");
        final var enableResult = service.setEnabledBatch(List.of("example.alpha", "example.beta"), true);
        assertTrue(enableResult.accepted(), enableResult.message());
        assertEquals("PLUGIN_BATCH_ENABLE_PENDING", enableResult.code());
        assertEquals(1, hotLoaded.size());
        assertTrue(hotLoaded.get(0).getFileName().toString().contains("beta"));
        assertTrue(new dev.turboism.config.RuntimeConfigRepository(home, ignored -> {})
                .disabledPlugins()
                .isEmpty());
    }

    @Test
    void uninstallBatchContainsHotUnloadAndClearCrashFaultExceptions() throws Exception {
        installNow("example.alpha", "1.0.0");
        installNow("example.beta", "1.0.0");
        final RuntimePluginManagementService service = service(Optional::empty);
        final java.util.Set<String> loaded = new java.util.HashSet<>(List.of("example.alpha", "example.beta"));
        service.bindHotReloadCoordinator(new dev.turboism.core.plugin.PluginHotReloadPort() {
            @Override
            public void clearCrashFault(final String pluginId) {
                throw new IllegalStateException("simulated crash fault clear failure");
            }

            @Override
            public boolean isHotReloadSafe(final Path artifactPath) {
                return true;
            }

            @Override
            public boolean isLoaded(final String pluginId) {
                return loaded.contains(pluginId);
            }

            @Override
            public HotReloadResult hotLoad(final Path artifactPath) {
                return HotReloadResult.rejected("UNSUPPORTED", "not used");
            }

            @Override
            public HotReloadResult hotUnload(final String pluginId) {
                if ("example.alpha".equals(pluginId)) {
                    throw new IllegalStateException("simulated hot-unload crash");
                }
                loaded.remove(pluginId);
                return HotReloadResult.success();
            }

            @Override
            public HotReloadResult hotReplace(
                    final String pluginId, final Path stagedArtifact, final Path installedTarget) {
                return HotReloadResult.rejected("UNSUPPORTED", "not used");
            }
        });

        final var result = service.uninstallBatch(List.of("example.alpha", "example.beta"));
        assertTrue(result.accepted(), result.message());
        assertEquals("PLUGIN_BATCH_UNINSTALL_PENDING", result.code());
        assertTrue(result.message().contains("1 applied immediately"), result.message());
        assertTrue(result.message().contains("1 pending restart"), result.message());
        assertFalse(Files.exists(home.resolve("plugins/example.beta.jar")));
        assertTrue(Files.exists(home.resolve("plugins/example.alpha.jar")));
        assertTrue(service.pendingOperations().operations().stream()
                .anyMatch(op -> "example.alpha".equals(op.pluginId()) && "UNINSTALL".equals(op.type())));
    }

    @Test
    void restrictedModeTogglePreservesDisabledPluginsAndSyncsSettingsAuthority() throws Exception {
        installNow("example.alpha", "1.0.0");
        installNow("example.beta", "1.0.0");
        installNow("example.gamma", "1.0.0");

        final RuntimePluginManagementService service = service(Optional::empty);
        assertTrue(service.setEnabled("example.gamma", false).accepted());

        final java.util.Set<String> loaded = new java.util.HashSet<>(List.of("example.alpha", "example.beta"));
        final java.util.List<String> unloaded = new java.util.ArrayList<>();
        final java.util.List<String> hotLoaded = new java.util.ArrayList<>();
        service.bindHotReloadCoordinator(new dev.turboism.core.plugin.PluginHotReloadPort() {
            @Override
            public void clearCrashFault(final String pluginId) {}

            @Override
            public boolean isHotReloadSafe(final Path artifactPath) {
                return true;
            }

            @Override
            public boolean isLoaded(final String pluginId) {
                return loaded.contains(pluginId);
            }

            @Override
            public HotReloadResult hotLoad(final Path artifactPath) {
                final String name = artifactPath.getFileName().toString().replace(".jar", "");
                hotLoaded.add(name);
                loaded.add(name);
                return HotReloadResult.success();
            }

            @Override
            public HotReloadResult hotUnload(final String pluginId) {
                unloaded.add(pluginId);
                loaded.remove(pluginId);
                return HotReloadResult.success();
            }

            @Override
            public HotReloadResult hotReplace(
                    final String pluginId, final Path stagedArtifact, final Path installedTarget) {
                return HotReloadResult.rejected("UNSUPPORTED", "not used");
            }
        });

        final var enterResult = service.setRestrictedMode(true);
        assertTrue(enterResult.accepted(), enterResult.message());
        assertEquals("PLUGIN_RESTRICTED_MODE_ENABLED_APPLIED", enterResult.code());
        assertEquals(List.of("example.beta", "example.alpha"), unloaded);

        final RuntimeConfigRepository repo = new RuntimeConfigRepository(home, ignored -> {});
        assertTrue(repo.safeMode(), "config.json safeMode must be true");
        assertEquals(java.util.Set.of("example.gamma"), repo.disabledPlugins(), "disabledPlugins must be untouched");
        assertTrue(
                new dev.turboism.config.RuntimeSettingsFileService(home, () -> {})
                        .read()
                        .safeMode(),
                "Settings authority must observe safeMode=true");

        final CorePluginManagement.RestrictedModeStatus activeStatus = service.restrictedModeStatus();
        assertTrue(activeStatus.active());
        assertTrue(activeStatus.persistedSafeMode());
        assertFalse(activeStatus.sessionSafeMode());
        assertEquals(2, activeStatus.pausedCount());
        assertEquals(0, activeStatus.restartRequiredCount());

        final var exitResult = service.setRestrictedMode(false);
        assertTrue(exitResult.accepted(), exitResult.message());
        assertEquals("PLUGIN_RESTRICTED_MODE_DISABLED_APPLIED", exitResult.code());
        assertEquals(List.of("example.alpha", "example.beta"), hotLoaded);
        assertFalse(loaded.contains("example.gamma"), "disabled plugin must stay unloaded");

        assertFalse(repo.safeMode(), "config.json safeMode must be false after exit");
        assertEquals(
                java.util.Set.of("example.gamma"), repo.disabledPlugins(), "disabledPlugins must remain untouched");
        assertFalse(
                new dev.turboism.config.RuntimeSettingsFileService(home, () -> {})
                        .read()
                        .safeMode(),
                "Settings authority must observe safeMode=false");
        assertFalse(service.restrictedModeStatus().active());
    }

    @Test
    void exitingSessionSafeModeReleasesSessionWithoutMutatingConfigJson() throws Exception {
        installNow("example.alpha", "1.0.0");
        installNow("example.beta", "1.0.0");

        final RuntimePluginManagementService service = service(Optional::empty);
        assertTrue(service.setEnabled("example.beta", false).accepted());
        service.bindSessionSafeMode(true);

        final java.util.Set<String> loaded = new java.util.HashSet<>();
        service.bindHotReloadCoordinator(new dev.turboism.core.plugin.PluginHotReloadPort() {
            @Override
            public void clearCrashFault(final String pluginId) {}

            @Override
            public boolean isHotReloadSafe(final Path artifactPath) {
                return true;
            }

            @Override
            public boolean isLoaded(final String pluginId) {
                return loaded.contains(pluginId);
            }

            @Override
            public HotReloadResult hotLoad(final Path artifactPath) {
                loaded.add(artifactPath.getFileName().toString().replace(".jar", ""));
                return HotReloadResult.success();
            }

            @Override
            public HotReloadResult hotUnload(final String pluginId) {
                loaded.remove(pluginId);
                return HotReloadResult.success();
            }

            @Override
            public HotReloadResult hotReplace(
                    final String pluginId, final Path stagedArtifact, final Path installedTarget) {
                return HotReloadResult.rejected("UNSUPPORTED", "not used");
            }
        });

        final CorePluginManagement.RestrictedModeStatus before = service.restrictedModeStatus();
        assertTrue(before.active());
        assertFalse(before.persistedSafeMode());
        assertTrue(before.sessionSafeMode());
        assertEquals(1, before.pausedCount());

        final Path configFile = home.resolve("config.json");
        final String configBefore = Files.readString(configFile);

        final var exitResult = service.setRestrictedMode(false);
        assertTrue(exitResult.accepted(), exitResult.message());
        assertEquals("PLUGIN_RESTRICTED_MODE_DISABLED_APPLIED", exitResult.code());
        assertTrue(loaded.contains("example.alpha"));
        assertFalse(loaded.contains("example.beta"));
        assertEquals(configBefore, Files.readString(configFile), "session-only exit must not rewrite config.json");

        final CorePluginManagement.RestrictedModeStatus after = service.restrictedModeStatus();
        assertFalse(after.active());
        assertFalse(after.sessionSafeMode());
        assertFalse(after.persistedSafeMode());
    }

    @Test
    void restrictedModePreservesPendingOperationsAndRejectsDuringRecovery() throws Exception {
        installNow("example.alpha", "1.0.0");
        final RuntimePluginManagementService service = service(Optional::empty);
        assertTrue(service.uninstall("example.alpha").accepted());
        assertEquals(1, service.pendingOperations().operations().size());

        assertTrue(service.setRestrictedMode(true).accepted());
        assertEquals(1, service.pendingOperations().operations().size());
        assertTrue(service.setRestrictedMode(false).accepted());
        assertEquals(1, service.pendingOperations().operations().size());

        // Corrupt pending.json to trigger recovery-required guard
        Files.writeString(home.resolve("state/runtime/plugin-management/pending.json"), "{corrupt-json");
        final var rejected = service.setRestrictedMode(true);
        assertFalse(rejected.accepted());
        assertEquals("PLUGIN_PENDING_RECOVERY_REQUIRED", rejected.code());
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
