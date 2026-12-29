package dev.turboism.pluginmanagement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.plugin.PluginHotReloadPort;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.pluginmanagement.catalog.RuntimePluginCatalogService;
import dev.turboism.pluginmanagement.catalog.RuntimePluginDevReloadService;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.runtime.PluginCatalogService;
import dev.turboism.sdk.runtime.PluginDevReloadService;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import dev.turboism.sdk.ui.UserFileRequest;
import dev.turboism.task.RuntimePluginTaskScheduler;
import dev.turboism.userfile.RuntimeUserFileAccessService;
import dev.turboism.userfile.UserFileGrantSource;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class RuntimePluginDevBridgeTest {

    private static final String CALLER_ID = "dev.turboism.test.caller";

    @TempDir
    Path tempDir;

    @Test
    void enforcesPermissionsFailClosedForCatalogInspectAndReload() throws Exception {
        final Path home = tempDir.resolve("perm-home");
        final Path jar = tempDir.resolve("sample.jar");
        Files.write(jar, jarBytes("example.perm", "1.0.0", true, List.of(), Map.of()));

        final DisposableScope scope = new DisposableScope();
        final RuntimeScheduler scheduler = scheduler();
        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, List::of)) {
            final UserFileHandle handle = issueReadHandle(CALLER_ID, jar, scheduler, scope);
            final PermissionChecker none = PermissionChecker.from(List.of());
            final RuntimePluginCatalogService catalog = new RuntimePluginCatalogService(CALLER_ID, none, mgmt);
            final RuntimePluginDevReloadService reload = new RuntimePluginDevReloadService(CALLER_ID, none, mgmt);

            assertThrows(CubismPermissionException.class, catalog::listPlugins);
            assertThrows(CubismPermissionException.class, () -> catalog.pluginDetails("example.perm"));
            assertThrows(CubismPermissionException.class, catalog::devContract);
            assertThrows(CubismPermissionException.class, () -> catalog.inspectPackage(handle));
            assertThrows(CubismPermissionException.class, () -> reload.hotReload(handle));
            assertThrows(CubismPermissionException.class, () -> reload.setEnabled("example.perm", false));
        } finally {
            scope.close();
            scheduler.shutdown();
        }
    }

    @Test
    void inspectsJarAndPythonZipOfflineWithoutExtractingTemporaryFiles() throws Exception {
        final Path home = tempDir.resolve("inspect-home");
        final Path dropDir = tempDir.resolve("packages");
        Files.createDirectories(dropDir);

        final Path validJar = dropDir.resolve("valid.jar");
        Files.write(validJar, jarBytes("example.valid", "1.2.3", true, List.of(), Map.of()));

        final Path hooksJar = dropDir.resolve("hooks.jar");
        Files.write(
                hooksJar,
                jarBytes(
                        "example.hooks",
                        "1.0.0",
                        true,
                        List.of(),
                        Map.of("META-INF/turboism/hooks", "example.Hook\n".getBytes(StandardCharsets.UTF_8))));

        final Path unsafeCapJar = dropDir.resolve("unsafe-cap.jar");
        Files.write(unsafeCapJar, jarBytes("example.unsafe", "1.0.0", true, List.of("agent-hook"), Map.of()));

        final Path brokenJar = dropDir.resolve("broken.jar");
        Files.writeString(brokenJar, "not-a-valid-jar", StandardCharsets.UTF_8);

        final Path validPythonZip = dropDir.resolve("py-valid.zip");
        Files.write(validPythonZip, pythonZipBytes("example.py", "0.5.0", true));

        final Path brokenZip = dropDir.resolve("py-broken.zip");
        Files.writeString(brokenZip, "not-a-zip", StandardCharsets.UTF_8);

        final List<Path> filesBefore = listAllFiles(dropDir);
        final DisposableScope scope = new DisposableScope();
        final RuntimeScheduler scheduler = scheduler();
        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, List::of)) {
            final PermissionChecker perms = permissionsOf(
                    PermissionIds.TURBOISM_PLUGIN_CATALOG_READ, PermissionIds.TURBOISM_PLUGIN_PACKAGE_INSPECT);
            final RuntimePluginCatalogService catalog = new RuntimePluginCatalogService(CALLER_ID, perms, mgmt);

            final var validReport = catalog.inspectPackage(issueReadHandle(CALLER_ID, validJar, scheduler, scope));
            assertTrue(validReport.valid());
            assertTrue(validReport.hotReloadSafe());
            assertEquals("java", validReport.runtimeKind());
            assertEquals("example.valid", validReport.descriptor().orElseThrow().id());
            assertEquals("1.2.3", validReport.descriptor().orElseThrow().version());

            final var hooksReport = catalog.inspectPackage(issueReadHandle(CALLER_ID, hooksJar, scheduler, scope));
            assertFalse(hooksReport.hotReloadSafe());
            assertFalse(hooksReport.hotReloadBlockers().isEmpty());

            final var unsafeCapReport =
                    catalog.inspectPackage(issueReadHandle(CALLER_ID, unsafeCapJar, scheduler, scope));
            assertFalse(unsafeCapReport.hotReloadSafe());
            assertFalse(unsafeCapReport.hotReloadBlockers().isEmpty());

            final var brokenJarReport = catalog.inspectPackage(issueReadHandle(CALLER_ID, brokenJar, scheduler, scope));
            assertFalse(brokenJarReport.valid());
            assertFalse(brokenJarReport.hotReloadSafe());
            assertFalse(brokenJarReport.errorCodes().isEmpty());
            assertNoHostPaths(brokenJarReport.message(), dropDir, home);

            final var validPyReport =
                    catalog.inspectPackage(issueReadHandle(CALLER_ID, validPythonZip, scheduler, scope));
            assertTrue(validPyReport.valid());
            assertEquals("python", validPyReport.runtimeKind());
            assertEquals("example.py", validPyReport.descriptor().orElseThrow().id());
            assertEquals("0.5.0", validPyReport.descriptor().orElseThrow().version());

            final var brokenZipReport = catalog.inspectPackage(issueReadHandle(CALLER_ID, brokenZip, scheduler, scope));
            assertFalse(brokenZipReport.valid());
            assertFalse(brokenZipReport.hotReloadSafe());
            assertFalse(brokenZipReport.errorCodes().isEmpty());

            final var contract = catalog.devContract();
            assertFalse(contract.frameworkVersion().isBlank());
            assertFalse(contract.apiVersion().isBlank());
            assertTrue(contract.knownPermissions().contains(PermissionIds.TURBOISM_PLUGIN_CATALOG_READ));
            assertTrue(contract.knownPermissions().contains(PermissionIds.TURBOISM_PLUGIN_PACKAGE_INSPECT));
            assertTrue(contract.knownPermissions().contains(PermissionIds.TURBOISM_PLUGIN_DEV_RELOAD));
            assertTrue(contract.supportedPackageExtensions().containsAll(List.of("jar", "zip")));
        } finally {
            scope.close();
            scheduler.shutdown();
        }
        assertEquals(filesBefore, listAllFiles(dropDir), "Offline inspection must leave zero temporary files on disk");
    }

    @Test
    void inspectPackageRejectsPythonZipsWithDisallowedOrNativeExtensionsWithoutTempFiles() throws Exception {
        final Path home = tempDir.resolve("ext-inspect-home");
        final Path dropDir = tempDir.resolve("ext-packages");
        Files.createDirectories(dropDir);

        final Map<String, String> cases = new java.util.LinkedHashMap<>();
        cases.put("py-demo/__pycache__/mod.PYC", "ARCHIVE_DISALLOWED_EXTENSION");
        cases.put("py-demo/sub/helper.pyo", "ARCHIVE_DISALLOWED_EXTENSION");
        cases.put("py-demo/vendor/dep.whl", "ARCHIVE_DISALLOWED_EXTENSION");
        cases.put("py-demo/vendor/legacy.EGG", "ARCHIVE_DISALLOWED_EXTENSION");
        cases.put("py-demo/native/libfoo.so", "ARCHIVE_NATIVE_BINARY_DISALLOWED");
        cases.put("py-demo/native/ext.PYD", "ARCHIVE_NATIVE_BINARY_DISALLOWED");
        cases.put("py-demo/bin/sub/helper.DLL", "ARCHIVE_NATIVE_BINARY_DISALLOWED");
        cases.put("py-demo/lib/libbar.dylib", "ARCHIVE_NATIVE_BINARY_DISALLOWED");

        final List<Path> zipPaths = new java.util.ArrayList<>();
        final List<String> expectedCodes = new java.util.ArrayList<>();
        int index = 0;
        for (final var entry : cases.entrySet()) {
            final Path zip = dropDir.resolve("bad-ext-" + (index++) + ".zip");
            Files.write(
                    zip,
                    pythonZipBytesWithExtras(
                            "example.py.ext",
                            "1.0.0",
                            true,
                            Map.of(entry.getKey(), "payload".getBytes(StandardCharsets.UTF_8))));
            zipPaths.add(zip);
            expectedCodes.add(entry.getValue());
        }

        final List<Path> filesBefore = listAllFiles(dropDir);
        final DisposableScope scope = new DisposableScope();
        final RuntimeScheduler scheduler = scheduler();
        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, List::of)) {
            final PermissionChecker perms = permissionsOf(PermissionIds.TURBOISM_PLUGIN_PACKAGE_INSPECT);
            final RuntimePluginCatalogService catalog = new RuntimePluginCatalogService(CALLER_ID, perms, mgmt);
            for (int i = 0; i < zipPaths.size(); i++) {
                final var report =
                        catalog.inspectPackage(issueReadHandle(CALLER_ID, zipPaths.get(i), scheduler, scope));
                assertFalse(
                        report.valid(),
                        "Expected rejection for " + zipPaths.get(i).getFileName());
                assertFalse(report.hotReloadSafe());
                assertEquals("python", report.runtimeKind());
                assertEquals("PYTHON_PLUGIN_ZIP_INVALID", report.code());
                assertTrue(report.errorCodes().contains("PYTHON_PLUGIN_ZIP_INVALID"));
                assertTrue(report.message().contains(expectedCodes.get(i)), report.message());
                assertNoHostPaths(report.message(), dropDir, home);
            }
        } finally {
            scope.close();
            scheduler.shutdown();
        }
        assertEquals(filesBefore, listAllFiles(dropDir), "Offline inspection must leave zero temporary files on disk");
    }

    @Test
    void inspectPackageReportsMalformedAndIncompatibleCubismSidecarForPythonZips() throws Exception {
        final Path home = tempDir.resolve("sidecar-inspect-home");
        final Path dropDir = tempDir.resolve("sidecar-packages");
        Files.createDirectories(dropDir);

        final Path invalidJsonZip = dropDir.resolve("sidecar-invalid-json.zip");
        Files.write(
                invalidJsonZip,
                pythonZipBytesWithExtras(
                        "example.py.sidecar",
                        "1.0.0",
                        true,
                        Map.of("py-demo/cubism-versions.json", "{not-json".getBytes(StandardCharsets.UTF_8))));

        final Path badFormatZip = dropDir.resolve("sidecar-bad-format.zip");
        Files.write(
                badFormatZip,
                pythonZipBytesWithExtras(
                        "example.py.sidecar",
                        "1.0.0",
                        true,
                        Map.of(
                                "py-demo/cubism-versions.json",
                                "{\"format\":\"wrong/v0\",\"plugin\":\"example.py.sidecar\",\"supportedVersions\":[\"5.2.0\"]}"
                                        .getBytes(StandardCharsets.UTF_8))));

        final Path mismatchIdZip = dropDir.resolve("sidecar-mismatch-id.zip");
        Files.write(
                mismatchIdZip,
                pythonZipBytesWithExtras(
                        "example.py.sidecar",
                        "1.0.0",
                        true,
                        Map.of(
                                "py-demo/cubism-versions.json",
                                "{\"format\":\"turboism.plugin-cubism-versions/v1\",\"plugin\":\"other.plugin\",\"supportedVersions\":[\"5.2.0\"]}"
                                        .getBytes(StandardCharsets.UTF_8))));

        final Path oversizedZip = dropDir.resolve("sidecar-oversized.zip");
        final byte[] oversizedBytes = new byte[64 * 1024 + 128];
        final java.util.Random rng = new java.util.Random(42L);
        for (int i = 0; i < oversizedBytes.length; i++) {
            oversizedBytes[i] = (byte) ('a' + rng.nextInt(26));
        }
        Files.write(
                oversizedZip,
                pythonZipBytesWithExtras(
                        "example.py.sidecar", "1.0.0", true, Map.of("py-demo/cubism-versions.json", oversizedBytes)));

        final Path validSidecarZip = dropDir.resolve("sidecar-valid.zip");
        Files.write(
                validSidecarZip,
                pythonZipBytesWithExtras(
                        "example.py.sidecar",
                        "1.0.0",
                        true,
                        Map.of(
                                "py-demo/cubism-versions.json",
                                "{\"format\":\"turboism.plugin-cubism-versions/v1\",\"plugin\":\"example.py.sidecar\",\"supportedVersions\":[\"5.1.0\",\"5.2.0\"]}"
                                        .getBytes(StandardCharsets.UTF_8))));

        final DisposableScope scope = new DisposableScope();
        final RuntimeScheduler scheduler = scheduler();
        try {
            final PermissionChecker perms = permissionsOf(PermissionIds.TURBOISM_PLUGIN_PACKAGE_INSPECT);

            // Offline environment (active Cubism version empty): malformed sidecars fail, valid sidecar passes.
            try (var offlineMgmt =
                    new RuntimePluginManagementService(home.resolve("offline"), Optional::empty, List::of)) {
                final RuntimePluginCatalogService offlineCatalog =
                        new RuntimePluginCatalogService(CALLER_ID, perms, offlineMgmt);

                final var invalidJsonReport =
                        offlineCatalog.inspectPackage(issueReadHandle(CALLER_ID, invalidJsonZip, scheduler, scope));
                assertFalse(invalidJsonReport.valid());
                assertTrue(invalidJsonReport.errorCodes().contains("CUBISM_SIDECAR_INVALID_JSON"));

                final var badFormatReport =
                        offlineCatalog.inspectPackage(issueReadHandle(CALLER_ID, badFormatZip, scheduler, scope));
                assertFalse(badFormatReport.valid());
                assertTrue(badFormatReport.errorCodes().contains("CUBISM_SIDECAR_BAD_FORMAT"));

                final var mismatchReport =
                        offlineCatalog.inspectPackage(issueReadHandle(CALLER_ID, mismatchIdZip, scheduler, scope));
                assertFalse(mismatchReport.valid());
                assertTrue(mismatchReport.errorCodes().contains("CUBISM_SIDECAR_PLUGIN_MISMATCH"));

                final var oversizedReport =
                        offlineCatalog.inspectPackage(issueReadHandle(CALLER_ID, oversizedZip, scheduler, scope));
                assertFalse(oversizedReport.valid());
                assertTrue(oversizedReport.errorCodes().contains("CUBISM_SIDECAR_TOO_LARGE"));

                final var offlineValidReport =
                        offlineCatalog.inspectPackage(issueReadHandle(CALLER_ID, validSidecarZip, scheduler, scope));
                assertTrue(offlineValidReport.valid(), offlineValidReport.message());
                assertTrue(offlineValidReport.errorCodes().isEmpty());
            }

            // Active Cubism version compatible (5.2.0): valid sidecar passes.
            try (var matchingMgmt =
                    new RuntimePluginManagementService(home.resolve("matching"), Optional::empty, List::of)) {
                matchingMgmt.bindCubismVersion(() -> Optional.of("5.2.0"));
                final RuntimePluginCatalogService matchingCatalog =
                        new RuntimePluginCatalogService(CALLER_ID, perms, matchingMgmt);
                final var matchingReport =
                        matchingCatalog.inspectPackage(issueReadHandle(CALLER_ID, validSidecarZip, scheduler, scope));
                assertTrue(matchingReport.valid(), matchingReport.message());
                assertTrue(matchingReport.errorCodes().isEmpty());
            }

            // Active Cubism version incompatible (5.3.0): valid sidecar fails with CUBISM_SIDECAR_INCOMPATIBLE.
            try (var incompatibleMgmt =
                    new RuntimePluginManagementService(home.resolve("incompatible"), Optional::empty, List::of)) {
                incompatibleMgmt.bindCubismVersion(() -> Optional.of("5.3.0"));
                final RuntimePluginCatalogService incompatibleCatalog =
                        new RuntimePluginCatalogService(CALLER_ID, perms, incompatibleMgmt);
                final var incompatibleReport = incompatibleCatalog.inspectPackage(
                        issueReadHandle(CALLER_ID, validSidecarZip, scheduler, scope));
                assertFalse(incompatibleReport.valid());
                assertTrue(incompatibleReport.errorCodes().contains("CUBISM_SIDECAR_INCOMPATIBLE"));
            }
        } finally {
            scope.close();
            scheduler.shutdown();
        }
    }

    @Test
    void hotReloadIncrementsGenerationRollsBackOnFailureAndProtectsCoreSelfAndUnsafePlugins() throws Exception {
        final Path home = tempDir.resolve("reload-home");
        final Path v1Jar = tempDir.resolve("demo-1.0.0.jar");
        final Path v2Jar = tempDir.resolve("demo-1.1.0.jar");
        final Path v3Jar = tempDir.resolve("demo-1.2.0.jar");
        final Path noHotReloadJar = tempDir.resolve("static-1.0.0.jar");
        final Path hooksJar = tempDir.resolve("hooks-1.0.0.jar");
        final Path coreJar = tempDir.resolve("core-1.0.0.jar");
        final Path mcpJar = tempDir.resolve("mcp-1.0.0.jar");
        final Path selfJar = tempDir.resolve("self-1.0.0.jar");

        Files.write(v1Jar, jarBytes("example.demo", "1.0.0", true, List.of(), Map.of()));
        Files.write(v2Jar, jarBytes("example.demo", "1.1.0", true, List.of(), Map.of()));
        Files.write(v3Jar, jarBytes("example.demo", "1.2.0", true, List.of(), Map.of()));
        Files.write(noHotReloadJar, jarBytes("example.static", "1.0.0", false, List.of(), Map.of()));
        Files.write(
                hooksJar,
                jarBytes(
                        "example.hooks",
                        "1.0.0",
                        true,
                        List.of(),
                        Map.of("META-INF/turboism/hooks", "example.Hook\n".getBytes(StandardCharsets.UTF_8))));
        Files.write(coreJar, jarBytes("turboism.core", "1.0.0", true, List.of(), Map.of()));
        Files.write(mcpJar, jarBytes("dev.turboism.plugin.mcp", "1.0.0", true, List.of(), Map.of()));
        Files.write(selfJar, jarBytes(CALLER_ID, "1.0.0", true, List.of(), Map.of()));

        final Map<String, Long> generations = new HashMap<>();
        final AtomicBoolean failNextReloadWithRollback = new AtomicBoolean(false);
        final PluginHotReloadPort fakePort = new PluginHotReloadPort() {
            @Override
            public void clearCrashFault(final String pluginId) {}

            @Override
            public boolean isHotReloadSafe(final Path artifactPath) {
                return true;
            }

            @Override
            public HotReloadResult hotLoad(final Path artifactPath) {
                generations.put("example.demo", 1L);
                return HotReloadResult.success();
            }

            @Override
            public HotReloadResult hotReplace(
                    final String pluginId, final Path stagedArtifact, final Path installedTarget) {
                if (failNextReloadWithRollback.getAndSet(false)) {
                    return HotReloadResult.rolledBack(
                            "ENABLE_FAILED",
                            "enable failed for " + stagedArtifact + " (restored " + installedTarget + ")");
                }
                try {
                    Files.copy(stagedArtifact, installedTarget, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                } catch (java.io.IOException io) {
                    return HotReloadResult.failed("COPY_FAILED", io.getMessage());
                }
                generations.merge(pluginId, 1L, Long::sum);
                return HotReloadResult.success();
            }

            @Override
            public HotReloadResult hotUnload(final String pluginId) {
                generations.remove(pluginId);
                return HotReloadResult.success();
            }

            @Override
            public boolean isLoaded(final String pluginId) {
                return generations.containsKey(pluginId);
            }

            @Override
            public OptionalLong activeGeneration(final String pluginId) {
                final Long gen = generations.get(pluginId);
                return gen == null ? OptionalLong.empty() : OptionalLong.of(gen);
            }
        };

        final DisposableScope scope = new DisposableScope();
        final RuntimeScheduler scheduler = scheduler();
        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, List::of)) {
            mgmt.bindHotReloadCoordinator(fakePort);
            final PermissionChecker perms = permissionsOf(
                    PermissionIds.TURBOISM_PLUGIN_CATALOG_READ,
                    PermissionIds.TURBOISM_PLUGIN_PACKAGE_INSPECT,
                    PermissionIds.TURBOISM_PLUGIN_DEV_RELOAD);
            final RuntimePluginCatalogService catalog = new RuntimePluginCatalogService(CALLER_ID, perms, mgmt);
            final RuntimePluginDevReloadService reload = new RuntimePluginDevReloadService(CALLER_ID, perms, mgmt);

            // 1. Initial hot-reload (new install) -> generation 1
            final var first = reload.hotReload(issueReadHandle(CALLER_ID, v1Jar, scheduler, scope));
            assertTrue(first.accepted(), "Expected initial hotReload accepted: " + first);
            assertEquals(Optional.of("example.demo"), first.pluginId());
            assertEquals(Optional.of("1.0.0"), first.version());
            assertEquals(OptionalLong.of(1L), first.generation());
            assertNoHostPaths(first.message(), tempDir, home);

            // 2. Second hot-reload (upgrade) -> generation 2
            final var second = reload.hotReload(issueReadHandle(CALLER_ID, v2Jar, scheduler, scope));
            assertTrue(second.accepted(), "Expected upgrade hotReload accepted: " + second);
            assertEquals(Optional.of("1.1.0"), second.version());
            assertEquals(OptionalLong.of(2L), second.generation());
            assertNoHostPaths(second.message(), tempDir, home);

            // Catalog reflects generation 2 and version 1.1.0
            final PluginCatalogService.PluginSummary listed = catalog.listPlugins().stream()
                    .filter(p -> "example.demo".equals(p.id()))
                    .findFirst()
                    .orElseThrow();
            assertEquals("1.1.0", listed.version());
            assertEquals(2L, listed.generation());
            assertTrue(listed.hotReloadSupported());

            // 3. Rollback on enable() failure -> generation remains 2, rolledBack=true, no path leak
            failNextReloadWithRollback.set(true);
            final var rolledBack = reload.hotReload(issueReadHandle(CALLER_ID, v3Jar, scheduler, scope));
            assertFalse(rolledBack.accepted());
            assertTrue(rolledBack.rolledBack());
            assertEquals(OptionalLong.of(2L), rolledBack.generation());
            assertNoHostPaths(rolledBack.message(), tempDir, home);

            // 4. Fail-closed rejections: hotReload=false, hooks, core, mcp, self
            final var staticRejected = reload.hotReload(issueReadHandle(CALLER_ID, noHotReloadJar, scheduler, scope));
            assertFalse(staticRejected.accepted());

            final var hooksRejected = reload.hotReload(issueReadHandle(CALLER_ID, hooksJar, scheduler, scope));
            assertFalse(hooksRejected.accepted());

            final var coreReloadRejected = reload.hotReload(issueReadHandle(CALLER_ID, coreJar, scheduler, scope));
            assertFalse(coreReloadRejected.accepted());

            final var mcpReloadRejected = reload.hotReload(issueReadHandle(CALLER_ID, mcpJar, scheduler, scope));
            assertFalse(mcpReloadRejected.accepted());

            final var selfReloadRejected = reload.hotReload(issueReadHandle(CALLER_ID, selfJar, scheduler, scope));
            assertFalse(selfReloadRejected.accepted());

            // 5. setEnabled protections and normal toggle
            assertFalse(reload.setEnabled("turboism.core", false).accepted());
            assertFalse(reload.setEnabled("dev.turboism.plugin.mcp", false).accepted());
            assertFalse(reload.setEnabled(CALLER_ID, false).accepted());

            final PluginDevReloadService.HotReloadOutcome disabled = reload.setEnabled("example.demo", false);
            assertTrue(disabled.accepted(), "Expected disable accepted: " + disabled);
            final PluginDevReloadService.HotReloadOutcome reenabled = reload.setEnabled("example.demo", true);
            assertTrue(reenabled.accepted(), "Expected re-enable accepted: " + reenabled);
        } finally {
            scope.close();
            scheduler.shutdown();
        }
    }

    private static PermissionChecker permissionsOf(final String... ids) {
        final Set<String> granted = Set.of(ids);
        return (permissionId, operation) -> {
            if (!granted.contains(permissionId)) {
                throw new CubismPermissionException(
                        "Missing required permission " + permissionId + " for " + operation);
            }
        };
    }

    private static void assertNoHostPaths(final String text, final Path... forbiddenRoots) {
        if (text == null) {
            return;
        }
        for (final Path root : forbiddenRoots) {
            assertFalse(
                    text.contains(root.toAbsolutePath().toString()),
                    "Response must not leak host path " + root + ": " + text);
        }
    }

    private static List<Path> listAllFiles(final Path dir) throws Exception {
        try (Stream<Path> stream = Files.walk(dir)) {
            return stream.sorted().toList();
        }
    }

    private static RuntimeScheduler scheduler() {
        return new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(1, 32, ignored -> {}, Clock.systemUTC()),
                ignored -> {});
    }

    private static UserFileHandle issueReadHandle(
            final String pluginId, final Path file, final RuntimeScheduler scheduler, final DisposableScope scope)
            throws Exception {
        final RuntimeUserFileAccessService files = new RuntimeUserFileAccessService(
                pluginId,
                Set.of(PermissionIds.TURBOISM_UI_FILE_CHOOSER_REQUEST, PermissionIds.TURBOISM_FILE_READ),
                UserFileGrantSource.fixedSelection(file),
                new RuntimePluginTaskScheduler(pluginId, scheduler, scope),
                scope);
        return files.request(new UserFileRequest(
                        "plugin-dev-test",
                        "Select plugin package",
                        List.of(),
                        UserFileMode.READ,
                        UserFileLifetime.UNTIL_DISABLE))
                .toCompletableFuture()
                .get(2, TimeUnit.SECONDS)
                .handle()
                .orElseThrow();
    }

    private static byte[] jarBytes(
            final String id,
            final String version,
            final boolean hotReload,
            final List<String> capabilities,
            final Map<String, byte[]> extraEntries)
            throws Exception {
        final StringBuilder caps = new StringBuilder();
        for (int i = 0; i < capabilities.size(); i++) {
            if (i > 0) caps.append(',');
            caps.append('"').append(capabilities.get(i)).append('"');
        }
        final String entrypoint = "example.Plugin";
        final String descriptor = "{\"format\":\"turboism.plugin.meta\",\"schemaVersion\":3,\"id\":\"" + id
                + "\",\"name\":\"Demo\",\"version\":\"" + version + "\",\"description\":\"Demo plugin\","
                + "\"entrypoints\":[\"" + entrypoint + "\"],\"turboismApi\":\"[0.67.0,1.0.0)\","
                + "\"authors\":[{\"name\":\"Test\"}],\"license\":\"MIT\",\"website\":\"https://example.test\","
                + "\"resources\":[],\"i18n\":{\"baseName\":\"META-INF/turboism/i18n/messages\",\"locales\":[]},"
                + "\"dependencies\":[],\"permissions\":[],\"capabilities\":[" + caps + "],"
                + "\"environment\":{\"requiresCubism\":false,\"ui\":\"none\"},"
                + "\"lifecycle\":{\"hotReload\":" + hotReload + "},"
                + "\"category\":\"development\",\"tags\":[\"test\"]}";
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (JarOutputStream jar = new JarOutputStream(out)) {
            putEntry(jar, "META-INF/turboism/plugin.json", descriptor.getBytes(StandardCharsets.UTF_8));
            putEntry(
                    jar,
                    "META-INF/turboism/i18n/messages.properties",
                    "plugin.name=Demo\nplugin.description=Demo\n".getBytes(StandardCharsets.UTF_8));
            putEntry(jar, entrypoint.replace('.', '/') + ".class", new byte[] {0});
            for (final var entry : extraEntries.entrySet()) {
                putEntry(jar, entry.getKey(), entry.getValue());
            }
        }
        return out.toByteArray();
    }

    private static byte[] pythonZipBytes(final String id, final String version, final boolean hotReload)
            throws Exception {
        return pythonZipBytesWithExtras(id, version, hotReload, Map.of());
    }

    private static byte[] pythonZipBytesWithExtras(
            final String id, final String version, final boolean hotReload, final Map<String, byte[]> extraEntries)
            throws Exception {
        final String descriptor = "{\"schemaVersion\":2,\"id\":\"" + id
                + "\",\"name\":\"PyDemo\",\"version\":\"" + version + "\",\"description\":\"Python demo\","
                + "\"language\":\"py\",\"entry\":\"main.py\","
                + "\"permissions\":[\"turboism.cubism.model.read\"],"
                + "\"lifecycle\":{\"hotReload\":" + hotReload + "}}";
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            putEntry(zip, "py-demo/plugin.json", descriptor.getBytes(StandardCharsets.UTF_8));
            putEntry(
                    zip,
                    "py-demo/main.py",
                    "def init(ctx): pass\ndef enable(): pass\n".getBytes(StandardCharsets.UTF_8));
            for (final var entry : extraEntries.entrySet()) {
                putEntry(zip, entry.getKey(), entry.getValue());
            }
        }
        return out.toByteArray();
    }

    private static void putEntry(final ZipOutputStream zip, final String name, final byte[] bytes) throws Exception {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(bytes);
        zip.closeEntry();
    }
}
