package dev.turboism.pluginmanagement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.internal.core.CorePluginManagement;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Schema v3 classification must propagate into installed-plugin management rows. */
class PluginMetadataPropagationTest {
    @TempDir
    Path home;

    @Test
    void v3InstalledPluginExposesRegisteredCategoryAndOrderedTags() throws Exception {
        installJar("v3.plugin", "1.0.0", "modeling", List.of("parameter", "batch-edit"));

        final CorePluginManagement.PluginInfo row = row("v3.plugin");

        assertEquals("modeling", row.category());
        assertEquals(List.of("parameter", "batch-edit"), row.tags());
    }

    @Test
    void v2InstalledPluginFallsBackToOtherWithEmptyTags() throws Exception {
        installJar("v2.plugin", "1.0.0", null, List.of());

        final CorePluginManagement.PluginInfo row = row("v2.plugin");

        assertEquals("other", row.category());
        assertEquals(List.of(), row.tags());
    }

    @Test
    void wellFormedUnknownCategoryFallsBackToOtherWithoutRewritingDescriptor() throws Exception {
        installJar("unknown-category.plugin", "1.0.0", "custom-tooling", List.of("local"));

        final CorePluginManagement.PluginInfo row = row("unknown-category.plugin");

        assertEquals("other", row.category());
        assertEquals(List.of("local"), row.tags());
    }

    @Test
    void pendingInstallRowUsesOtherWithEmptyTags() throws Exception {
        writePendingInstall("pending.plugin", "1.0.0");

        final CorePluginManagement.PluginInfo row = service().plugins().stream()
                .filter(plugin -> plugin.id().equals("pending.plugin"))
                .findFirst()
                .orElseThrow();

        assertEquals("NOT_INSTALLED", row.effectiveState());
        assertEquals(Optional.of("INSTALL"), row.pendingOperation());
        assertEquals("other", row.category());
        assertEquals(List.of(), row.tags());
    }

    @Test
    void builtInCoreFallbackRowUsesSystemCategory() {
        final CorePluginManagement.PluginInfo core = service().plugins().stream()
                .filter(CorePluginManagement.PluginInfo::core)
                .findFirst()
                .orElseThrow();

        assertEquals("system", core.category());
        assertEquals(List.of(), core.tags());
    }

    @Test
    void pluginInfoTagsAreDefensivelyCopied() {
        final List<String> mutable = new ArrayList<>(List.of("parameter"));
        final CorePluginManagement.PluginInfo row = new CorePluginManagement.PluginInfo(
                "example.plugin",
                "Example",
                "1.0.0",
                "",
                "ENABLED",
                "ENABLED",
                false,
                Optional.empty(),
                "modeling",
                mutable);

        mutable.add("mutated-after-copy");
        assertNotSame(mutable, row.tags());
        assertEquals(List.of("parameter"), row.tags());
        assertThrows(UnsupportedOperationException.class, () -> row.tags().add("mutated"));
    }

    @Test
    void categoryDefaultsToOtherForNullPresentation() {
        final CorePluginManagement.PluginInfo row = new CorePluginManagement.PluginInfo(
                "example.plugin", "Example", "1.0.0", "", "ENABLED", "ENABLED", false, Optional.empty(), null, null);
        assertEquals("other", row.category());
        assertEquals(List.of(), row.tags());
    }

    private void installJar(final String id, final String version, final String category, final List<String> tags)
            throws Exception {
        final Path target = home.resolve("plugins").resolve(id + ".jar");
        Files.createDirectories(target.getParent());
        if (category == null) {
            Files.write(target, PluginManagementPackageFixture.pluginJarBytes(id, version));
        } else {
            Files.write(target, PluginManagementPackageFixture.pluginJarBytesV3(id, version, category, tags));
        }
    }

    @Test
    void unknownInstalledCategoryEmitsStructuredDiagnosticThroughServiceSink() throws Exception {
        installJar("unknown.plugin", "1.0.0", "custom-tooling", List.of("local"));
        final List<String> diagnostics = new ArrayList<>();
        final RuntimePluginManagementService service = RuntimePluginManagementService.withMetadataLocale(
                home, List::of, () -> Locale.ENGLISH, diagnostics::add);

        final CorePluginManagement.PluginInfo row = service.plugins().stream()
                .filter(plugin -> plugin.id().equals("unknown.plugin"))
                .findFirst()
                .orElseThrow();

        assertEquals("other", row.category());
        assertEquals(List.of("local"), row.tags());
        assertEquals(1, diagnostics.size(), diagnostics.toString());
        assertTrue(diagnostics.get(0).startsWith("PLUGIN_CATEGORY_UNKNOWN: "), diagnostics.get(0));
        assertTrue(diagnostics.get(0).contains("unknown.plugin"), diagnostics.get(0));
        assertTrue(diagnostics.get(0).contains("custom-tooling"), diagnostics.get(0));
    }

    @Test
    void registeredAndV2InstalledCategoriesEmitNoCategoryDiagnostic() throws Exception {
        installJar("v3.plugin", "1.0.0", "modeling", List.of("parameter"));
        installJar("v2.plugin", "1.0.0", null, List.of());
        final List<String> diagnostics = new ArrayList<>();
        final RuntimePluginManagementService service = RuntimePluginManagementService.withMetadataLocale(
                home, List::of, () -> Locale.ENGLISH, diagnostics::add);

        service.plugins();

        assertEquals(List.of(), diagnostics, diagnostics.toString());
    }

    @Test
    void loadFailureAndRuntimeCrashDiagnosticsPropagateThroughPluginsAndDetails() throws Exception {
        installJar("dep.broken", "1.2.0", "modeling", List.of("parameter"));
        installJar("py.crashed", "2.0.0", "workflow", List.of("python"));
        installJar("cascade.crashed", "1.0.0", "workflow", List.of());

        final RuntimePluginManagementService service = service();
        service.bindLoadFailureCodes(() -> java.util.Map.of(
                "dep.broken", "DEPENDENCY_FAILED",
                "py.crashed", "WORKER_CRASHED",
                "cascade.crashed", "DEPENDENCY_CRASHED"));
        service.bindLoadFailures(() -> java.util.Map.of(
                "dep.broken", "Missing required dependency: dev.turboism.base >= 2.0.0",
                "py.crashed", "Worker exited unexpectedly (code 137)\nstderr: MemoryError in worker.py",
                "cascade.crashed", "Cascade unloaded after required dependency py.crashed crashed"));

        final CorePluginManagement.PluginInfo depRow = service.plugins().stream()
                .filter(plugin -> plugin.id().equals("dep.broken"))
                .findFirst()
                .orElseThrow();
        assertEquals("DEPENDENCY_FAILED", depRow.effectiveState());
        final CorePluginManagement.FailureDiagnostic depDiag =
                depRow.failureDiagnostic().orElseThrow();
        assertEquals("DEPENDENCY_FAILED", depDiag.code());
        assertEquals("Missing required dependency: dev.turboism.base >= 2.0.0", depDiag.summary());
        assertEquals(Optional.of("Missing required dependency: dev.turboism.base >= 2.0.0"), depDiag.detail());

        final CorePluginManagement.PluginDetails crashDetails =
                service.details("py.crashed").orElseThrow();
        assertEquals("WORKER_CRASHED", crashDetails.plugin().effectiveState());
        final CorePluginManagement.FailureDiagnostic crashDiag =
                crashDetails.plugin().failureDiagnostic().orElseThrow();
        assertEquals("WORKER_CRASHED", crashDiag.code());
        assertEquals("Worker exited unexpectedly (code 137)", crashDiag.summary());
        assertTrue(crashDiag.detail().orElseThrow().contains("MemoryError in worker.py"));

        final CorePluginManagement.PluginDetails cascadeDetails =
                service.details("cascade.crashed").orElseThrow();
        assertEquals("DEPENDENCY_CRASHED", cascadeDetails.plugin().effectiveState());
        assertEquals(
                "DEPENDENCY_CRASHED",
                cascadeDetails.plugin().failureDiagnostic().orElseThrow().code());

        final CorePluginManagement.PluginInfo withCore =
                dev.turboism.pluginmanagement.lifecycle.PluginMetadataProjection.withCoreFlag(depRow);
        assertEquals(Optional.of(depDiag), withCore.failureDiagnostic());
    }

    private void writePendingInstall(final String pluginId, final String version) throws Exception {
        final Path journal = home.resolve("state/runtime/plugin-management/pending.json");
        Files.createDirectories(journal.getParent());
        Files.writeString(journal, """
            {
              "format": "turboism.plugin.pending",
              "schemaVersion": 1,
              "operations": [
                {
                  "type": "INSTALL",
                  "pluginId": "%s",
                  "stagedJar": "",
                  "version": "%s",
                  "descriptorSha256": "",
                  "jarSha256": "",
                  "jarSize": 0
                }
              ]
            }
            """.formatted(pluginId, version));
    }

    private CorePluginManagement.PluginInfo row(final String pluginId) {
        final List<CorePluginManagement.PluginInfo> rows = service().plugins().stream()
                .filter(plugin -> plugin.id().equals(pluginId))
                .toList();
        assertTrue(rows.size() == 1, "expected exactly one row for " + pluginId + " but got " + rows);
        return rows.get(0);
    }

    private RuntimePluginManagementService service() {
        return new RuntimePluginManagementService(home, Optional::empty, List::of);
    }
}
