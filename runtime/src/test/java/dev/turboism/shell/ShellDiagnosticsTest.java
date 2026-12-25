package dev.turboism.shell;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.internal.TurboismEndpoints;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.internal.core.CoreUpdateService;
import dev.turboism.internal.core.CubismJvmSettingsService;
import dev.turboism.internal.core.GuidePreferences;
import dev.turboism.internal.core.KeybindingService;
import dev.turboism.internal.core.OptimizationSettingsService;
import dev.turboism.internal.core.ShellServices;
import dev.turboism.internal.core.UpdateNotesService;
import dev.turboism.runtime.json.RuntimeJson;
import dev.turboism.sdk.runtime.RuntimeLogReader;
import dev.turboism.sdk.runtime.RuntimeSettingsService;
import dev.turboism.sdk.ui.settings.SettingsContributionSource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ShellDiagnosticsTest {

    @Test
    void collectsMetadataFormatsRedactedMarkdownAndCapsLongIssueUrls() {
        final List<CorePluginManagement.PluginInfo> manyPlugins = new ArrayList<>();
        manyPlugins.add(new CorePluginManagement.PluginInfo(
                CorePluginManagement.CORE_PLUGIN_ID,
                "Turboism Core",
                "0.70.19",
                "Core shell",
                "ACTIVE",
                "ACTIVE",
                true,
                Optional.empty(),
                "core",
                List.of()));
        for (int i = 1; i <= 90; i++) {
            manyPlugins.add(new CorePluginManagement.PluginInfo(
                    "community.plugin.number-" + i + ".with-long-identifier",
                    "Community Plugin " + i,
                    "1.2." + i,
                    "Plugin description",
                    "ACTIVE",
                    "ACTIVE",
                    false,
                    Optional.empty(),
                    "workflow",
                    i % 2 == 0 ? List.of("python") : List.of()));
        }

        final ShellServices services = createServices(
                manyPlugins,
                Optional.of(new ShellServices.HostIdentity(
                        "Live2D Cubism Editor", "5.3.02", Optional.of("2025/09/10"), 503020001)));
        final DiagnosticsRedactor redactor = new DiagnosticsRedactor("/home/alice", "alice");
        final ShellDiagnostics diagnostics = new ShellDiagnostics(
                services, redactor, () -> "0.70.19+build.42", () -> "0.70.19", () -> "GraalVM 25.0.4");

        final ShellDiagnostics.Snapshot snapshot = diagnostics.collect();
        assertEquals(90, snapshot.installedPluginCount());
        assertEquals("Live2D Cubism Editor 5.3.02 (build 503020001)", snapshot.cubismDisplay("Unavailable"));
        assertEquals("graalvm", snapshot.jvmMode());
        assertEquals("zgc", snapshot.gcMode());
        assertEquals("balanced4g", snapshot.memoryProfile());

        final String markdown = diagnostics.formatSystemInfoMarkdown(snapshot);
        assertTrue(markdown.contains("0.70.19+build.42"));
        assertTrue(markdown.contains("Live2D Cubism Editor 5.3.02 (build 503020001)"));
        assertTrue(markdown.contains("GraalVM 25.0.4"));
        assertTrue(markdown.contains("zgc"));
        assertTrue(markdown.contains("Plugins (90 installed)"));

        final String issueUrl = diagnostics.buildGitHubIssueUrl(snapshot);
        assertTrue(issueUrl.startsWith(TurboismEndpoints.GITHUB_NEW_ISSUE_URL + "?body="));
        assertTrue(issueUrl.length() < ShellDiagnostics.MAX_ISSUE_URL_LENGTH, "URL length: " + issueUrl.length());
        assertTrue(ShellWindowHost.httpLinkAllowed(issueUrl));
        assertTrue(InfoWindows.isAllowedAboutLink(issueUrl));
        assertTrue(issueUrl.contains("Export%20Diagnostics%20%28ZIP%29") || issueUrl.contains("Export%20Diagnostics"));
    }

    @Test
    void exportsRedactedZipBundleWithSystemInfoPluginsJsonAndBoundedLogs(@TempDir final Path tempDir)
            throws IOException {
        final Path logDir = tempDir.resolve("logs");
        Files.createDirectories(logDir);
        final Path activeLog = logDir.resolve("session-active.log");
        final Path olderLog = logDir.resolve("session-older.log");
        Files.writeString(
                olderLog,
                "2026-01-01T00:00:00Z [INFO] [auth] Authorization: Bearer super-secret-token-12345\n"
                        + "2026-01-01T00:00:01Z [INFO] [io] path=/home/alice/models/avatar.cmo3\n",
                StandardCharsets.UTF_8);
        Files.writeString(
                activeLog,
                "2026-01-02T00:00:00Z [ERROR] [net] api_key=" + "sk" + "-abcdefghijklmnop123456\n"
                        + "2026-01-02T00:00:01Z [INFO] [user] triggered by alice\n",
                StandardCharsets.UTF_8);

        final List<CorePluginManagement.PluginInfo> pluginList = List.of(new CorePluginManagement.PluginInfo(
                "demo.plugin",
                "Demo Plugin for alice",
                "1.0.0",
                "desc",
                "ACTIVE",
                "ACTIVE",
                false,
                Optional.of("INSTALL"),
                "workflow",
                List.of("python")));
        final ShellServices services = createServices(
                pluginList,
                Optional.of(
                        new ShellServices.HostIdentity("Live2D Cubism Editor", "5.3.02", Optional.empty(), 503020001)));
        final ShellDiagnostics diagnostics = new ShellDiagnostics(
                services,
                new DiagnosticsRedactor("/home/alice", "alice"),
                () -> "0.70.19",
                () -> "0.70.19",
                () -> "OpenJDK 17");
        final RuntimeLogReader logReader = () -> new RuntimeLogReader.Snapshot(
                Optional.of(logDir), Optional.of(activeLog), List.of("buffered fallback"));

        // Verify .zip extension is appended automatically when omitted.
        final Path exported = DiagnosticsBundleExporter.export(tempDir.resolve("diag-bundle"), diagnostics, logReader);
        assertTrue(exported.getFileName().toString().endsWith(".zip"));
        assertTrue(Files.isRegularFile(exported));

        final Map<String, String> entries = readZipEntries(exported);
        assertTrue(entries.containsKey(DiagnosticsBundleExporter.SYSTEM_INFO_ENTRY));
        assertTrue(entries.containsKey(DiagnosticsBundleExporter.PLUGINS_JSON_ENTRY));
        assertTrue(entries.containsKey("logs/session-active.log"));
        assertTrue(entries.containsKey("logs/session-older.log"));

        final String systemInfo = entries.get(DiagnosticsBundleExporter.SYSTEM_INFO_ENTRY);
        assertTrue(systemInfo.contains("Live2D Cubism Editor 5.3.02 (build 503020001)"));
        assertTrue(systemInfo.contains("GC Mode: zgc"));

        final JsonNode pluginsJson =
                RuntimeJson.strict().readTree(entries.get(DiagnosticsBundleExporter.PLUGINS_JSON_ENTRY));
        assertTrue(pluginsJson.isArray());
        assertEquals(1, pluginsJson.size());
        assertEquals("demo.plugin", pluginsJson.get(0).get("id").asText());
        assertEquals("python", pluginsJson.get(0).get("runtimeKind").asText());
        assertFalse(pluginsJson.get(0).get("name").asText().contains("alice"));

        final String activeContent = entries.get("logs/session-active.log");
        assertFalse(activeContent.contains("sk" + "-abcdefghijklmnop123456"));
        assertFalse(activeContent.contains("alice"));
        assertTrue(activeContent.contains("<redacted>"));
        assertTrue(activeContent.contains("<user>"));

        final String olderContent = entries.get("logs/session-older.log");
        assertFalse(olderContent.contains("super-secret-token-12345"));
        assertFalse(olderContent.contains("/home/alice"));
        assertTrue(olderContent.contains("<user-home>/models/avatar.cmo3"));

        // Verify volume cap truncates oversized logs cleanly.
        final Path cappedZip =
                DiagnosticsBundleExporter.export(tempDir.resolve("capped.zip"), diagnostics, logReader, 40L);
        final Map<String, String> cappedEntries = readZipEntries(cappedZip);
        assertTrue(cappedEntries.get("logs/session-active.log").contains("[truncated:"));
        assertFalse(cappedEntries.containsKey("logs/session-older.log"));
    }

    @Test
    void fallsBackToBufferedLinesWhenLogDirectoryIsUnavailable(@TempDir final Path tempDir) throws IOException {
        final ShellDiagnostics diagnostics = new ShellDiagnostics(
                createServices(List.of(), Optional.empty()),
                new DiagnosticsRedactor("/home/bob", "bob"),
                () -> "0.70.19",
                () -> "0.70.19",
                () -> "OpenJDK 17");
        final RuntimeLogReader logReader = () -> new RuntimeLogReader.Snapshot(
                Optional.empty(),
                Optional.empty(),
                List.of("2026-01-01T00:00:00Z [INFO] [runtime] loaded /home/bob/project.cmo3"));

        final Path exported = DiagnosticsBundleExporter.export(tempDir.resolve("fallback.zip"), diagnostics, logReader);
        final Map<String, String> entries = readZipEntries(exported);
        assertTrue(entries.containsKey(DiagnosticsBundleExporter.FALLBACK_SESSION_LOG_ENTRY));
        final String fallbackLog = entries.get(DiagnosticsBundleExporter.FALLBACK_SESSION_LOG_ENTRY);
        assertFalse(fallbackLog.contains("/home/bob"));
        assertTrue(fallbackLog.contains("<user-home>/project.cmo3"));
    }

    private static ShellServices createServices(
            final List<CorePluginManagement.PluginInfo> pluginList,
            final Optional<ShellServices.HostIdentity> hostIdentity) {
        final CorePluginManagement pluginManagement = new CorePluginManagement() {
            @Override
            public List<PluginInfo> plugins() {
                return pluginList;
            }

            @Override
            public OperationResult install() {
                return OperationResult.rejected("unavailable");
            }

            @Override
            public OperationResult uninstall(final String pluginId) {
                return OperationResult.rejected("unavailable");
            }

            @Override
            public OperationResult setEnabled(final String pluginId, final boolean enabled) {
                return OperationResult.rejected("unavailable");
            }
        };
        final CubismJvmSettingsService jvmSettings = new CubismJvmSettingsService() {
            @Override
            public CubismJvm read() {
                return CubismJvm.GRAALVM;
            }

            @Override
            public CubismJvm save(final CubismJvm value) {
                return value;
            }

            @Override
            public GcMode gcMode() {
                return GcMode.ZGC;
            }

            @Override
            public MemoryProfile memoryProfile() {
                return MemoryProfile.BALANCED_4G;
            }
        };
        return new ShellServices(
                RuntimeSettingsService.unavailable(),
                jvmSettings,
                OptimizationSettingsService.unavailable(),
                SettingsContributionSource.empty(),
                pluginManagement,
                ShellServices.FloatingPanelActions.unavailable(),
                RuntimeLogReader.unavailable(),
                CoreUpdateService.unavailable(),
                KeybindingService.unavailable(),
                GuidePreferences.unavailable(),
                UpdateNotesService.unavailable(),
                Optional.empty(),
                hostIdentity);
    }

    private static Map<String, String> readZipEntries(final Path zipFile) throws IOException {
        final Map<String, String> entries = new LinkedHashMap<>();
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(zipFile), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                entries.put(entry.getName(), new String(in.readAllBytes(), StandardCharsets.UTF_8));
                in.closeEntry();
            }
        }
        return entries;
    }
}
