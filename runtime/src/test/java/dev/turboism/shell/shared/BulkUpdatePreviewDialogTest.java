package dev.turboism.shell.shared;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.FrameworkBuildInfo;
import dev.turboism.pluginmanagement.PendingPluginOperations;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogArtifact;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogPermission;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogPlugin;
import dev.turboism.pluginmanagement.PluginCatalog.CatalogRelease;
import dev.turboism.pluginmanagement.PluginCatalogClient;
import dev.turboism.pluginmanagement.PluginCatalogStateStore;
import dev.turboism.pluginmanagement.PluginCatalogVerifier;
import dev.turboism.pluginmanagement.PluginMarketService;
import dev.turboism.pluginmanagement.RuntimePluginManagementService;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.test.plugin.FakePluginContext;
import java.awt.Component;
import java.awt.Container;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BulkUpdatePreviewDialogTest {

    @TempDir
    Path home;

    @Test
    void previewPanelLoadsChangelogsOnSelectionTogglesPermissionBannerAndFiltersSelectedItems() throws Exception {
        final PluginCatalogClient client = new PluginCatalogClient(
                PluginCatalogClient.CATALOG_URI, PluginCatalogClient.SIGNATURE_URI, Duration.ofSeconds(5), uri -> {
                    if (uri.getPath().endsWith("/changelogs/dev.turboism.official/2.0.0/CHANGELOG.md")) {
                        return mockHttp(uri, 200, "## Official 2.0.0\n\n- Faster mesh preview.");
                    }
                    if (uri.getPath().endsWith("/changelogs/com.community.tool/1.5.0/CHANGELOG.md")) {
                        return mockHttp(uri, 200, "## Community Tool 1.5.0\n\n- Added network sync.");
                    }
                    return mockHttp(uri, 404, "");
                });

        final CatalogRelease officialRelease =
                release("2.0.0", List.of(), "https://github.com/turboism/official/releases/tag/v2.0.0");
        final CatalogPlugin official = plugin("dev.turboism.official", "Official Tool", "official", officialRelease);

        final CatalogRelease thirdPartyRelease = release(
                "1.5.0",
                List.of(new CatalogPermission("turboism.network.fetch", "user", "Sync presets", false)),
                "https://github.com/community/tool/releases/tag/v1.5.0");
        final CatalogPlugin thirdParty = plugin("com.community.tool", "Community Tool", "community", thirdPartyRelease);

        final List<BulkUpdatePreviewDialog.UpdateItem> items = List.of(
                new BulkUpdatePreviewDialog.UpdateItem(
                        official,
                        "Official Tool",
                        "1.0.0",
                        officialRelease,
                        "https://plugin.turboism.dev/plugins/official"),
                new BulkUpdatePreviewDialog.UpdateItem(
                        thirdParty,
                        "Community Tool",
                        "1.4.0",
                        thirdPartyRelease,
                        "https://plugin.turboism.dev/plugins/tool"));

        final PluginLocalization i18n = FakePluginContext.passThroughLocalization(Locale.ENGLISH);
        try (var mgmt = new RuntimePluginManagementService(home, Optional::empty, List::of);
                var market = new PluginMarketService(
                        home,
                        client,
                        new PluginCatalogVerifier(),
                        new PluginCatalogStateStore(home),
                        new PendingPluginOperations(home),
                        mgmt,
                        Optional::empty,
                        FrameworkBuildInfo.current().apiVersion(),
                        ignored -> {})) {
            final AtomicReference<BulkUpdatePreviewDialog.PreviewPanel> panelRef = new AtomicReference<>();
            try {
                SwingUtilities.invokeAndWait(() -> panelRef.set(new BulkUpdatePreviewDialog.PreviewPanel(
                        i18n, market, 42L, Locale.ENGLISH, items, ignored -> {}, () -> {}, () -> {})));
                final BulkUpdatePreviewDialog.PreviewPanel panel = panelRef.get();

                // Row 0 is auto-selected -> Official 2.0.0 changelog loads asynchronously.
                awaitChangelogContains(panel, "Official 2.0.0");

                // Version transition formatting and initial permission banner visibility.
                SwingUtilities.invokeAndWait(() -> {
                    assertEquals("v1.0.0 \u2192 v2.0.0", panel.table().getValueAt(0, 2));
                    assertEquals("v1.4.0 \u2192 v1.5.0", panel.table().getValueAt(1, 2));
                    assertEquals(2, panel.selectedItems().size());
                    assertTrue(panel.confirmButton().isEnabled());
                    final JPanel permBanner = findByName(panel, "market.bulk.preview.permissions", JPanel.class);
                    assertTrue(permBanner.isVisible(), "Third-party permission warning must be visible");

                    // Select row 1 -> loads Community Tool changelog.
                    panel.table().setRowSelectionInterval(1, 1);
                });
                awaitChangelogContains(panel, "Community Tool 1.5.0");

                // Uncheck third-party plugin -> permission banner hides, only official remains selected.
                SwingUtilities.invokeAndWait(() -> {
                    panel.table().setValueAt(Boolean.FALSE, 1, 0);
                    assertEquals(1, panel.selectedItems().size());
                    assertEquals(
                            "dev.turboism.official",
                            panel.selectedItems().get(0).plugin().id());
                    final JPanel permBanner = findByName(panel, "market.bulk.preview.permissions", JPanel.class);
                    assertFalse(
                            permBanner.isVisible(),
                            "Permission warning should hide when third-party item is unchecked");

                    // Uncheck remaining plugin -> Confirm button disables.
                    panel.table().setValueAt(Boolean.FALSE, 0, 0);
                    assertTrue(panel.selectedItems().isEmpty());
                    assertFalse(panel.confirmButton().isEnabled());
                });
            } finally {
                if (panelRef.get() != null) {
                    SwingUtilities.invokeAndWait(() -> panelRef.get().dispose());
                }
            }
        }
    }

    private static void awaitChangelogContains(final BulkUpdatePreviewDialog.PreviewPanel panel, final String expected)
            throws Exception {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        final String[] text = new String[1];
        while (System.nanoTime() < deadline) {
            SwingUtilities.invokeAndWait(() -> text[0] = panel.changelogPane().getText());
            if (text[0] != null && text[0].contains(expected)) {
                return;
            }
            Thread.sleep(25);
        }
        assertTrue(
                text[0] != null && text[0].contains(expected),
                "Expected changelog pane to contain '" + expected + "', got: " + text[0]);
    }

    private static <T extends Component> T findByName(final Container root, final String name, final Class<T> type) {
        for (Component child : root.getComponents()) {
            if (name.equals(child.getName()) && type.isInstance(child)) {
                return type.cast(child);
            }
            if (child instanceof Container container) {
                final T nested = findByName(container, name, type);
                if (nested != null) {
                    return nested;
                }
            }
        }
        return null;
    }

    private static CatalogRelease release(
            final String version, final List<CatalogPermission> permissions, final String releaseUrl) {
        final CatalogArtifact artifact = new CatalogArtifact(
                "application/java-archive",
                "plugin-" + version + ".jar",
                "https://github.com/turboism/sample/releases/download/v" + version + "/plugin.jar",
                "0".repeat(64),
                "1".repeat(64),
                1024L);
        return new CatalogRelease(
                version,
                "stable",
                "active",
                Instant.now(),
                "workflow",
                List.of(),
                "[0.67.0,2.0.0)",
                false,
                List.of(),
                List.of("windows-x64", "linux-x64", "macos-arm64"),
                List.of(),
                permissions,
                releaseUrl,
                Optional.empty(),
                artifact,
                true);
    }

    private static CatalogPlugin plugin(
            final String id, final String name, final String trust, final CatalogRelease release) {
        return new CatalogPlugin(
                id,
                id.substring(id.lastIndexOf('.') + 1),
                name,
                "Summary for " + name,
                trust,
                "Author",
                "MIT",
                "https://github.com/turboism/" + id,
                "https://github.com/turboism/" + id + "/issues",
                Map.of(),
                List.of(release));
    }

    private static HttpURLConnection mockHttp(final URI uri, final int status, final String body) throws IOException {
        final byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        return new HttpURLConnection(uri.toURL()) {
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
                return status;
            }

            @Override
            public InputStream getInputStream() {
                return new ByteArrayInputStream(bytes);
            }

            @Override
            public InputStream getErrorStream() {
                return new ByteArrayInputStream(bytes);
            }
        };
    }
}
