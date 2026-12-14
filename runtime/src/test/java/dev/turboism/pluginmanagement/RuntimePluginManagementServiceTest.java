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
