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

    @Test
    void localJarPreflightRejectsIncompatibleApiAndMissingOrOutdatedDependenciesOffline() throws Exception {
        final Path incompatibleApi = home.resolve("bad-api.jar");
        Files.write(
                incompatibleApi,
                PluginManagementPackageFixture.pluginJarBytesWithManifest(
                        "example.badapi", "1.0.0", "[9.0.0,10.0.0)", "[]", true));

        final Path missingDep = home.resolve("missing-dep.jar");
        Files.write(
                missingDep,
                PluginManagementPackageFixture.pluginJarBytesWithManifest(
                        "example.missingdep",
                        "1.0.0",
                        "[0.67.0,1.0.0)",
                        "[{\"id\":\"example.required-lib\",\"type\":\"required\",\"version\":\"[1.0.0,2.0.0)\",\"ordering\":\"before\"}]",
                        true));

        try (RuntimePluginManagementService service = service(() -> Optional.of(incompatibleApi))) {
            final var apiResult = service.install();
            assertFalse(apiResult.accepted());
            assertEquals("TURBOISM_API_INCOMPATIBLE", apiResult.code());
        }

        try (RuntimePluginManagementService service = service(() -> Optional.of(missingDep))) {
            final var depMissing = service.install();
            assertFalse(depMissing.accepted());
            assertEquals("PLUGIN_DEPENDENCY_MISSING", depMissing.code());
        }

        // Install an outdated version of the required dependency -> PLUGIN_DEPENDENCY_INCOMPATIBLE
        installNow("example.required-lib", "0.5.0");
        try (RuntimePluginManagementService service = service(() -> Optional.of(missingDep))) {
            final var depOutdated = service.install();
            assertFalse(depOutdated.accepted());
            assertEquals("PLUGIN_DEPENDENCY_INCOMPATIBLE", depOutdated.code());
        }

        // No pending journal entries should have been written by any rejected preflight
        assertTrue(new PendingPluginOperations(home).operations().isEmpty());

        // Upgrade dependency to satisfy range -> install now succeeds
        installNow("example.required-lib", "1.2.0");
        try (RuntimePluginManagementService service = service(() -> Optional.of(missingDep))) {
            final var accepted = service.install();
            assertTrue(accepted.accepted(), accepted.message());
            assertEquals("PLUGIN_INSTALL_PENDING", accepted.code());
        }
    }

    @Test
    void localJarHotLoadsAndHotReplacesWhenEligibleAndFallsBackWhenHotReloadFalse() throws Exception {
        final String hotId = "dev.turboism.plugin.localhot";
        final Path v1Source = home.resolve("localhot-1.0.0.jar");
        final Path v2Source = home.resolve("localhot-2.0.0.jar");
        final Path nonHotSource = home.resolve("nonhot-1.0.0.jar");
        Files.write(v1Source, compiledHotPlugin(hotId, "1.0.0", true));
        Files.write(v2Source, compiledHotPlugin(hotId, "2.0.0", true));
        Files.write(nonHotSource, compiledHotPlugin("dev.turboism.plugin.nonhot", "1.0.0", false));

        final var scheduler = new dev.turboism.core.runtime.RuntimeScheduler(
                new dev.turboism.core.runtime.DefaultWorkBudgetPolicy(),
                new dev.turboism.core.runtime.work.PluginWorkExecutorRegistry(
                        1, 16, ignored -> {}, java.time.Clock.systemUTC()),
                ignored -> {});
        final var host = new dev.turboism.adapter.host.HostSession(Optional::empty);
        try (var runtime = new dev.turboism.kernel.LocalPluginRuntime(
                        home,
                        scheduler,
                        host.adapterAccess(),
                        new dev.turboism.kernel.KernelLog(home.resolve("logs/turboism.log")),
                        (dev.turboism.internal.core.ShellAdmission) null);
                var service = service(Optional::empty)) {
            runtime.loadAll();
            service.bindHotReloadCoordinator(runtime.hotReloadCoordinator());

            // 1. Fresh hot-load of hotReload=true JAR
            final var hotLoadResult = submitPathsAndWait(service, List.of(v1Source));
            assertTrue(hotLoadResult.accepted(), hotLoadResult.message());
            assertEquals("PLUGIN_HOT_APPLIED", hotLoadResult.code());
            assertTrue(runtime.hotReloadCoordinator().isLoaded(hotId));
            assertEquals(
                    "1.0.0",
                    runtime.loadedPlugins().stream()
                            .filter(p -> hotId.equals(p.id()))
                            .findFirst()
                            .orElseThrow()
                            .version());
            assertTrue(new PendingPluginOperations(home).operations().isEmpty());

            // 2. Hot-replace of already-loaded hotReload=true JAR
            final var hotReplaceResult = submitPathsAndWait(service, List.of(v2Source));
            assertTrue(hotReplaceResult.accepted(), hotReplaceResult.message());
            assertEquals("PLUGIN_HOT_APPLIED", hotReplaceResult.code());
            assertEquals(
                    "2.0.0",
                    runtime.loadedPlugins().stream()
                            .filter(p -> hotId.equals(p.id()))
                            .findFirst()
                            .orElseThrow()
                            .version());

            // 3. hotReload=false JAR falls back cleanly to pending staging
            final var fallbackResult = submitPathsAndWait(service, List.of(nonHotSource));
            assertTrue(fallbackResult.accepted(), fallbackResult.message());
            assertEquals("PLUGIN_INSTALL_PENDING", fallbackResult.code());
            assertEquals(1, new PendingPluginOperations(home).operations().size());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void requestInstallPathsInstallsMultiplePackagesSequentiallyAndRejectsUnsupportedExtensions() throws Exception {
        final Path jarPkg = home.resolve("multi-one.jar");
        Files.write(jarPkg, PluginManagementPackageFixture.pluginJarBytes("example.multi.one", "1.0.0"));
        final Path zipPkg = createPythonPluginZip("example.multi.py", "1.0.0");
        final Path unsupported = home.resolve("notes.txt");
        Files.writeString(unsupported, "not a plugin");

        try (RuntimePluginManagementService service = service(Optional::empty)) {
            // Single unsupported file -> PLUGIN_UNSUPPORTED_PACKAGE_TYPE
            final var unsupportedRes = submitPathsAndWait(service, List.of(unsupported));
            assertFalse(unsupportedRes.accepted());
            assertEquals("PLUGIN_UNSUPPORTED_PACKAGE_TYPE", unsupportedRes.code());

            // Multi-file valid batch (.jar + .zip) -> both installed sequentially
            final var batchRes = submitPathsAndWait(service, List.of(jarPkg, zipPkg));
            assertTrue(batchRes.accepted(), batchRes.message());
            assertTrue(
                    service.plugins().stream().anyMatch(p -> "example.multi.py".equals(p.id())),
                    "Python plugin zip must be installed by requestInstallPaths");
            assertTrue(new PendingPluginOperations(home)
                    .operations().stream().anyMatch(op -> "example.multi.one".equals(op.pluginId())));

            // Mixed batch with unsupported extension -> rejected upfront with PLUGIN_UNSUPPORTED_PACKAGE_TYPE
            final Path jarPkg2 = home.resolve("multi-two.jar");
            Files.write(jarPkg2, PluginManagementPackageFixture.pluginJarBytes("example.multi.two", "1.0.0"));
            final var mixedUnsupported = submitPathsAndWait(service, List.of(jarPkg2, unsupported));
            assertFalse(mixedUnsupported.accepted());
            assertEquals("PLUGIN_UNSUPPORTED_PACKAGE_TYPE", mixedUnsupported.code());

            // Mixed batch with valid .jar + corrupt .jar -> PLUGIN_BATCH_PARTIAL_FAILURE
            final Path corruptJar = home.resolve("corrupt.jar");
            Files.writeString(corruptJar, "not-a-valid-jar");
            final var partialRes = submitPathsAndWait(service, List.of(jarPkg2, corruptJar));
            assertFalse(partialRes.accepted());
            assertEquals("PLUGIN_BATCH_PARTIAL_FAILURE", partialRes.code());
        }
    }

    private static CorePluginManagement.OperationResult submitPathsAndWait(
            final RuntimePluginManagementService service, final List<Path> paths) throws Exception {
        final var future = new java.util.concurrent.CompletableFuture<CorePluginManagement.OperationResult>();
        service.requestInstallPaths(paths, future::complete);
        return future.get(10, java.util.concurrent.TimeUnit.SECONDS);
    }

    private byte[] compiledHotPlugin(final String pluginId, final String version, final boolean hotReload)
            throws Exception {
        final String suffix = pluginId.substring(pluginId.lastIndexOf('.') + 1);
        final String packageName = "dev/example/" + suffix;
        final String entrypoint = "dev.example." + suffix + ".TestEntrypoint";
        final String source = """
                package dev.example.%s;
                import dev.turboism.sdk.plugin.*;
                public final class TestEntrypoint implements TurboismPlugin {
                    public void init(PluginContext context) {}
                }
                """.formatted(suffix);
        final Path sourceFile =
                home.resolve("compile-" + suffix + "-" + version + "/" + packageName + "/TestEntrypoint.java");
        final Path classesDir = home.resolve("compile-" + suffix + "-" + version + "/classes");
        Files.createDirectories(sourceFile.getParent());
        Files.writeString(sourceFile, source, java.nio.charset.StandardCharsets.UTF_8);
        Files.createDirectories(classesDir);
        final var compiler = javax.tools.ToolProvider.getSystemJavaCompiler();
        final var errors = new java.io.ByteArrayOutputStream();
        assertEquals(
                0,
                compiler.run(
                        null,
                        null,
                        errors,
                        "-classpath",
                        System.getProperty("java.class.path"),
                        "-d",
                        classesDir.toString(),
                        sourceFile.toString()),
                "compilation failed: " + errors.toString(java.nio.charset.StandardCharsets.UTF_8));
        final String descriptor = """
                {"format":"turboism.plugin.meta","schemaVersion":3,"id":"%s","name":"Example","version":"%s",
                "description":"Example","entrypoints":["%s"],"turboismApi":"[0.67.0,1.0.0)",
                "authors":[{"name":"Turboism"}],"license":"MIT","website":"https://turboism.dev",
                "resources":[],"i18n":{"baseName":"META-INF/turboism/i18n/messages","locales":[]},
                "dependencies":[],"permissions":[],"capabilities":[],
                "environment":{"requiresCubism":false,"ui":"none"},
                "lifecycle":{"hotReload":%s},"category":"workflow","tags":["test"]}
                """.formatted(pluginId, version, entrypoint, hotReload);
        final var out = new java.io.ByteArrayOutputStream();
        try (var jar = new java.util.jar.JarOutputStream(out)) {
            jar.putNextEntry(new java.util.zip.ZipEntry("META-INF/turboism/plugin.json"));
            jar.write(descriptor.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            jar.closeEntry();
            jar.putNextEntry(new java.util.zip.ZipEntry("META-INF/turboism/i18n/messages.properties"));
            jar.write("plugin.name=Example\nplugin.description=Example\n"
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            jar.closeEntry();
            try (var compiled = Files.walk(classesDir)) {
                for (Path file : compiled.filter(Files::isRegularFile).sorted().toList()) {
                    jar.putNextEntry(new java.util.zip.ZipEntry(
                            classesDir.relativize(file).toString().replace('\\', '/')));
                    jar.write(Files.readAllBytes(file));
                    jar.closeEntry();
                }
            }
        }
        return out.toByteArray();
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
